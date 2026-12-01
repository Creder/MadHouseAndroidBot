package madhouse.bot.engine.domain

import madhouse.bot.engine.EngineRuntime
import madhouse.bot.engine.network.n
import madhouse.bot.engine.network.op
import madhouse.bot.engine.network.obj

import madhouse.bot.engine.network.ApiError
import madhouse.bot.engine.network.Stopped

import madhouse.bot.engine.network.GameApi

import madhouse.bot.data.JsonFiles
import madhouse.bot.data.PvpSettings
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.time.LocalDate
import kotlin.math.abs

private const val MAX_PVP_PILL_REFILLS_PER_DAY = 7

/** Утренняя докупка: в новые сутки добить энергию в пределах лимита 7 пилюльных refill/день. */
fun ensureDailyPvpEnergyRefill(
    api: GameApi,
    settings: PvpSettings,
    quotaFile: File,
    stopped: () -> Boolean,
    dayTracker: () -> LocalDate?,
    onDayTracked: (LocalDate) -> Unit,
) {
    if (!settings.enabled || !settings.buyEnergyPills) return
    val today = LocalDate.now()
    if (dayTracker() == today) return
    syncPvpRefillDay(quotaFile)
    try {
        val hub = api.obj("GET", "/api/combat")
        refillEnergyWithPillQuota(api, hub, settings, quotaFile, stopped)
    } catch (error: ApiError) {
        logPvp("PVP: докупка энергии — $error")
    }
    onDayTracked(today)
}

/** PVP после боя с боссом: при необходимости refill в рамках суточной квоты, затем бои. */
fun runPvpAfterBoss(
    api: GameApi,
    settings: PvpSettings,
    quotaFile: File,
    stopped: () -> Boolean,
) {
    if (!settings.enabled) return
    syncPvpRefillDay(quotaFile)
    var hub = try {
        api.obj("GET", "/api/combat")
    } catch (error: ApiError) {
        logPvp("PVP: не прочитал состояние — $error")
        return
    }
    hub = refillEnergyWithPillQuota(api, hub, settings, quotaFile, stopped) ?: return
    refreshPlayerStatsIfNeeded(api)
    if (playerMaxHealthForPvp() == null) {
        logPvp("PVP: нет maxHealth игрока — открой «Персонаж» или дождись чтения /api/me при старте")
        return
    }
    val energyLeft = hub.optJSONObject("energy")?.optInt("current", 0) ?: 0
    if (energyLeft <= 0) {
        if (settings.buyEnergyPills && pvpRefillQuotaLeft(quotaFile) <= 0) {
            logPvp("PVP: нет энергии, суточный лимит refill (7) исчерпан")
        }
        return
    }
    runPvpBattles(api, hub, settings, quotaFile, stopped)
}

private fun runPvpBattles(
    api: GameApi,
    hub: JSONObject,
    settings: PvpSettings,
    quotaFile: File,
    stopped: () -> Boolean,
) {
    var hub = hub
    var myRating = hub.optInt("combatRating", 0)
    EngineRuntime.player.noteCombatRating(myRating.toLong())
    val medkits = Medkits()
    medkits.type = "heal_full"
    while ((hub.optJSONObject("energy")?.optInt("current", 0) ?: 0) > 0) {
        if (stopped()) throw Stopped()
        myRating = hub.optInt("combatRating", myRating)
        var candidate = pickCandidate(hub, myRating)
        if (candidate == null) {
            var refreshed = 0
            while (refreshed < settings.maxRefreshes) {
                if (stopped()) throw Stopped()
                hub = try {
                    api.obj("POST", "/api/combat/candidates/refresh", JSONObject())
                } catch (error: ApiError) {
                    logPvp("PVP: обновление списка — $error")
                    break
                }
                refreshed++
                candidate = pickCandidate(hub, myRating)
                if (candidate != null) break
            }
        }
        if (candidate == null) {
            logPvp("PVP: нет подходящего противника (+30 рейтинг, выживаемый крит)")
            return
        }
        val candidateId = candidate.optString("candidateId")
        val name = candidate.obj("fighter")?.optString("displayName").orEmpty().ifBlank { "противник" }
        val started = try {
            api.obj(
                "POST",
                "/api/combat/battles",
                JSONObject().put("candidateId", candidateId).put("operationId", op("combat-start")),
            )
        } catch (error: ApiError) {
            logPvp("PVP: не начал бой — $error")
            return
        }
        if (started.opt("success") == false) {
            logPvp("PVP: ${started.optString("error")}")
            return
        }
        val battleId = started.optJSONObject("battle")?.optString("battleId").orEmpty()
        if (battleId.isBlank()) return
        logPvp("PVP: бой с $name")
        val outcome = pvpFightLoop(api, battleId, settings, medkits, stopped)
        logPvp("PVP: $outcome")
        hub = try {
            api.obj("GET", "/api/combat")
        } catch (_: Exception) {
            break
        }
        EngineRuntime.player.noteCombatRating(hub.optInt("combatRating", myRating).toLong())
        hub = refillEnergyWithPillQuota(api, hub, settings, quotaFile, stopped) ?: break
        if ((hub.optJSONObject("energy")?.optInt("current", 0) ?: 0) <= 0) break
    }
}

private fun refillEnergyWithPillQuota(
    api: GameApi,
    hub: JSONObject,
    settings: PvpSettings,
    quotaFile: File,
    stopped: () -> Boolean,
): JSONObject? {
    if (!settings.buyEnergyPills) return hub
    var current = hub
    var energy = current.optJSONObject("energy") ?: return current
    while (
        pvpRefillQuotaLeft(quotaFile) > 0 &&
        energy.optInt("current", 0) < energy.optInt("max", 4)
    ) {
        val price = energy.optJSONObject("refillPrice")
        if (price?.optString("currency") != "pills") break
        val amount = price.optInt("amount", 0)
        if (amount <= 0) break
        val leftBefore = pvpRefillQuotaLeft(quotaFile)
        logPvp("PVP: покупаю энергию за $amount пилюль (refill $leftBefore/$MAX_PVP_PILL_REFILLS_PER_DAY на сегодня)")
        val refill = try {
            api.obj("POST", "/api/combat/energy/refill", JSONObject().put("operationId", op("combat-refill")))
        } catch (error: ApiError) {
            logPvp("PVP: энергия — $error")
            break
        }
        if (refill.opt("success") == false) {
            logPvp("PVP: ${refill.optString("error")}")
            break
        }
        recordPvpPillRefill(quotaFile)
        val leftAfter = pvpRefillQuotaLeft(quotaFile)
        logPvp("PVP: энергия пополнена, осталось refill $leftAfter/$MAX_PVP_PILL_REFILLS_PER_DAY")
        current = current.copyEnergy(refill.optJSONObject("energy"))
        energy = current.optJSONObject("energy") ?: break
        sleepMs(400, stopped)
    }
    return current
}

private fun syncPvpRefillDay(quotaFile: File) {
    val today = LocalDate.now().toString()
    val root = readPvpRefillRoot(quotaFile)
    if (root.optString("date") != today) {
        root.put("date", today)
        root.put("pillRefillsUsed", 0)
        writePvpRefillRoot(quotaFile, root)
    }
}

private fun pvpRefillQuotaLeft(quotaFile: File): Int {
    syncPvpRefillDay(quotaFile)
    val used = readPvpRefillRoot(quotaFile).optInt("pillRefillsUsed", 0).coerceAtLeast(0)
    return (MAX_PVP_PILL_REFILLS_PER_DAY - used).coerceAtLeast(0)
}

private fun recordPvpPillRefill(quotaFile: File) {
    syncPvpRefillDay(quotaFile)
    val root = readPvpRefillRoot(quotaFile)
    val used = root.optInt("pillRefillsUsed", 0) + 1
    root.put("pillRefillsUsed", used)
    writePvpRefillRoot(quotaFile, root)
}

private fun readPvpRefillRoot(file: File): JSONObject {
    if (!file.isFile) return JSONObject()
    return try {
        JSONObject(file.readText(Charsets.UTF_8))
    } catch (_: Exception) {
        JSONObject()
    }
}

private fun writePvpRefillRoot(file: File, root: JSONObject) {
    if (root.optString("date").isBlank()) {
        root.put("date", LocalDate.now().toString())
    }
    JsonFiles.writeJson(file, root)
}

private fun JSONObject.copyEnergy(next: JSONObject?): JSONObject {
    if (next == null) return this
    val clone = JSONObject(this.toString())
    clone.put("energy", next)
    return clone
}

private fun refreshPlayerStatsIfNeeded(api: GameApi) {
    if (playerMaxHealthForPvp() != null) return
    try {
        EngineRuntime.player.publish(readPlayer(api.obj("GET", "/api/me")))
    } catch (_: Exception) {
    }
}

/** Max HP игрока с `/api/me` (карточка на UI), не из кандидатов. */
private fun playerMaxHealthForPvp(): Int? {
    val fromCard = EngineRuntime.player.card.value.stats
        .firstOrNull { it.first == "Здоровье" }
        ?.second
    if (fromCard != null && fromCard > 0L) {
        return fromCard.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
    }
    return null
}

/** Удар с учётом крита (aggression×5, как в бою). */
private fun opponentMaxHit(fighter: JSONObject, crit: Boolean): Long {
    val aggression = fighter.n("aggression")?.toLong() ?: 0L
    val baseHit = aggression * 5
    if (!crit) return baseHit
    val critMult = fighter.optDouble("criticalDamageMultiplier", 0.0)
    val mult = if (critMult > 0.0) critMult else 2.0
    return (baseHit * mult).toLong()
}

/** Не берём того, кто может убить одним критом при полном HP. */
private fun survivesOpponentCrit(fighter: JSONObject, playerMaxHp: Int): Boolean {
    if (playerMaxHp <= 0) return false
    val critChance = fighter.optDouble("critChance", 0.0)
    val worst = if (critChance > 0.0) {
        opponentMaxHit(fighter, crit = true)
    } else {
        opponentMaxHit(fighter, crit = false)
    }
    return playerMaxHp.toLong() > worst
}

private fun pickCandidate(hub: JSONObject, myRating: Int): JSONObject? {
    val playerMaxHp = playerMaxHealthForPvp() ?: return null
    val items = hub.optJSONArray("candidates") ?: return null
    val tier30 = (0 until items.length()).mapNotNull { items.optJSONObject(it) }
        .filter { it.optJSONObject("reward")?.optInt("combatRating", 0) == 30 }
        .filter { cand ->
            val fighter = cand.optJSONObject("fighter") ?: return@filter false
            survivesOpponentCrit(fighter, playerMaxHp)
        }
    if (tier30.isEmpty()) return null
    return tier30.minByOrNull { cand ->
        val fighter = cand.optJSONObject("fighter")
        val rating = fighter?.optInt("combatRating", 0) ?: 0
        abs(rating - myRating).toLong() * 1_000_000 +
            (fighter?.n("aggression")?.toLong() ?: 0L)
    }
}

private fun pvpFightLoop(
    api: GameApi,
    battleId: String,
    settings: PvpSettings,
    medkits: Medkits,
    stopped: () -> Boolean,
): String {
    while (true) {
        if (stopped()) throw Stopped()
        val battle = api.obj("GET", "/api/combat/battles/$battleId")
        val status = battle.optString("status").lowercase()
        if (status != "active") {
            val rating = battle.optInt("ratingAwarded", 0)
            return when {
                status == "won" -> "победа${if (rating > 0) ", рейтинг +$rating" else ""}"
                status == "lost" || status == "defeated" ->
                    "поражение${if (rating != 0) ", рейтинг $rating" else ""}"
                else -> status.ifBlank { "конец боя" }
            }
        }
        val hpNow = battle.optInt("playerHealth", 0)
        if (hpNow <= 0) {
            return "поражение (0 HP)"
        }
        waitPvpCooldown(battle, stopped)
        maybeHealPvp(api, battleId, battle, settings, medkits, stopped)
        val attack = try {
            api.obj(
                "POST",
                "/api/combat/battles/$battleId/attack",
                JSONObject().put("operationId", op("combat-attack")),
            )
        } catch (error: ApiError) {
            if (error.status == 429) {
                sleepMs(2000, stopped)
                continue
            }
            return "удар — $error"
        }
        if (attack.opt("success") == false) return attack.optString("error", "удар не прошёл")
        val next = attack.optJSONObject("battle")
        if (next != null && next.optString("status").lowercase() != "active") {
            val rating = next.optInt("ratingAwarded", attack.optInt("ratingAwarded", 0))
            val end = next.optString("status").lowercase()
            return when {
                end == "won" -> "победа, рейтинг +$rating"
                end == "lost" || end == "defeated" -> "поражение${if (rating != 0) ", рейтинг $rating" else ""}"
                next.optInt("playerHealth", 1) <= 0 -> "поражение (0 HP)"
                else -> next.optString("status")
            }
        }
        if (attack.optJSONObject("battle")?.optInt("playerHealth", 1) == 0 ||
            (next?.optInt("playerHealth", 1) ?: 1) <= 0
        ) {
            return "поражение (0 HP)"
        }
    }
}

private fun waitPvpCooldown(battle: JSONObject, stopped: () -> Boolean) {
    val until = parseUtc(battle.optString("cooldownUntilUtc"))
    if (until != null) sleepMs((until - System.currentTimeMillis()).coerceAtLeast(0), stopped)
}

private fun maybeHealPvp(
    api: GameApi,
    battleId: String,
    battle: JSONObject,
    settings: PvpSettings,
    medkits: Medkits,
    stopped: () -> Boolean,
) {
    val playerHp = battle.optInt("playerHealth", 0)
    if (playerHp <= 0) return
    val opponent = battle.optJSONObject("opponent") ?: return
    val critChance = opponent.optDouble("critChance", 0.0)
    val critHit = if (critChance > 0.0) opponentMaxHit(opponent, crit = true) else return
    if (playerHp.toLong() > critHit) return
    logPvp("PVP: возможен крит $critHit при $playerHp HP, пью heal_full")
    usePvpMedkit(api, battleId, settings, medkits, stopped)
}

private fun usePvpMedkit(
    api: GameApi,
    battleId: String,
    settings: PvpSettings,
    medkits: Medkits,
    stopped: () -> Boolean,
) {
    if (medkits.left == null) {
        val combat = try {
            api.obj("GET", "/api/combat")
        } catch (_: Exception) {
            null
        }
        var qty = 0
        val items = combat?.optJSONArray("combatItems") ?: JSONArray()
        for (i in 0 until items.length()) {
            val item = items.optJSONObject(i) ?: continue
            if (item.optString("type") == medkits.type) qty = item.optInt("quantity", 0)
        }
        medkits.remember(qty)
    }
    if ((medkits.left ?: 0) <= 0) {
        if (!settings.buyMedkits) {
            logPvp("PVP: нет heal_full")
            return
        }
        val bought = try {
            api.obj(
                "POST",
                "/api/me/bag/combat-items/buy",
                JSONObject()
                    .put("type", medkits.type)
                    .put("currency", "gold")
                    .put("quantity", 1)
                    .put("operationId", op()),
            )
        } catch (error: ApiError) {
            logPvp("PVP: докупка — $error")
            return
        }
        if (bought.opt("success") == false) {
            logPvp("PVP: ${bought.optString("error")}")
            return
        }
        medkits.remember(bought.obj("item")?.optInt("quantity") ?: 1)
    }
    val used = try {
        api.obj(
            "POST",
            "/api/combat/battles/$battleId/items/use",
            JSONObject().put("type", medkits.type).put("operationId", op("combat-item-use")),
        )
    } catch (error: ApiError) {
        logPvp("PVP: аптечка — $error")
        return
    }
    if (used.opt("success") == false) {
        logPvp("PVP: ${used.optString("error")}")
        medkits.left = 0
        return
    }
    medkits.remember(used.optInt("itemQuantity", (medkits.left ?: 1) - 1))
    logPvp("PVP: heal_full +${used.optInt("healthRestored", 0)}")
    waitPvpCooldown(used.optJSONObject("battle") ?: JSONObject(), stopped)
}