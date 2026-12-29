package madhouse.bot.engine.domain

import madhouse.bot.data.Settings
import madhouse.bot.data.medkitCurrencyLabel
import madhouse.bot.data.normalizeMedkitCurrency
import madhouse.bot.data.optBattleLeaderboard
import madhouse.bot.data.optBattleRoster
import madhouse.bot.engine.network.ApiError
import madhouse.bot.engine.network.GameApi
import madhouse.bot.engine.network.Stopped
import madhouse.bot.engine.network.n
import madhouse.bot.engine.network.obj
import madhouse.bot.engine.network.op
import madhouse.bot.engine.EngineRuntime
import madhouse.bot.engine.realtime.BattleHub
import madhouse.bot.engine.realtime.ServerClock
import org.json.JSONArray
import org.json.JSONObject

class Medkits {
    var left: Int? = null
    var type: String = "heal_10"

    fun bind(next: String) {
        if (next == type) return
        type = next
        left = null
    }

    fun remember(quantity: Int?) {
        if (quantity != null) left = quantity.coerceAtLeast(0)
    }
}

fun fight(
    api: GameApi,
    db: DropDb,
    hub: BattleHub,
    battleId: String,
    bossId: Int,
    playerId: Int,
    invite: String,
    delayMin: Long,
    delayMax: Long,
    medkits: Medkits,
    settings: () -> Settings,
    stopped: () -> Boolean,
    seed: JSONObject? = null,
): String {
    val label = db.name(bossId)
    hub.name(bossId, label)
    setEngineActivity("Бой · $label")
    repairIfBroken(api, stopped)
    hub.arm(battleId)
    val started = System.currentTimeMillis()
    EngineRuntime.battlePanel.show(label, null, null, null)
    try {
        val outcome = fightLoop(
            api,
            db,
            hub,
            battleId,
            bossId,
            label,
            playerId,
            invite,
            delayMin,
            delayMax,
            medkits,
            settings,
            stopped,
            seed,
        )
        val seconds = (System.currentTimeMillis() - started) / 1000
        return "$outcome, длился ${seconds / 60}м ${seconds % 60}с, $label"
    } finally {
        hub.leave(battleId)
        EngineRuntime.battlePanel.clear()
        ServerClock.clear()
    }
}

private fun postBattle(name: String, battle: JSONObject?, elapsed: String?, playerId: Int?) {
    EngineRuntime.battlePanel.show(
        name,
        battle?.n("bossHealth"),
        battle?.n("bossMaxHealth"),
        battle?.optBattleRoster(),
        elapsed,
        battle?.n("playerHealth"),
        battle?.n("myDamage"),
        playerId,
        battle?.optBattleLeaderboard(),
        battle?.optLong("leaderPlayerId")?.takeIf { it != 0L }
            ?: battle?.n("leaderPlayerId")?.toLong(),
    )
}

private fun fightLoop(
    api: GameApi,
    db: DropDb,
    hub: BattleHub,
    battleId: String,
    bossId: Int,
    label: String,
    playerId: Int,
    invite: String,
    delayMin: Long,
    delayMax: Long,
    medkits: Medkits,
    settings: () -> Settings,
    stopped: () -> Boolean,
    seed: JSONObject?,
): String {
    var toldStop = false
    var gateAt = 0L
    var battle: JSONObject? = seed
    var receivedAt = if (seed != null) System.currentTimeMillis() else 0L
    if (seed != null) markBattleClock(seed, receivedAt)
    while (true) {
        if (stopped()) throw Stopped()
        val snap = settings()
        if (battle == null) {
            battle = api.obj("GET", "/api/bosses/battles/$battleId")
            receivedAt = System.currentTimeMillis()
            markBattleClock(battle, receivedAt)
        }
        val current = battle ?: continue
        postBattle(label, current, null, playerId)
        val status = current.optString("status")
        if (status.isNotBlank() && status != "active") {
            return finish(
                api,
                db,
                hub,
                battleId,
                bossId,
                label,
                status,
                current,
                stopped
            )
        }
        if (!inBattle(current, playerId)) return "тебя нет в этом бою"
        if (!snap.useMedkits && (current.n("playerHealth") ?: 1) <= 0) {
            val ended = hold(api, db, hub, battleId, bossId, label, current, settings, stopped)
            if (ended == null) {
                battle = null
                continue
            }
            return ended
        }
        waitAttack(current, receivedAt, stopped)
        if (snap.useMedkits && (current.n("playerHealth") ?: 1) <= 0) {
            if (!drinkOnce(
                    api,
                    battleId,
                    current,
                    medkits,
                    snap,
                    delayMin,
                    delayMax,
                    stopped
                )
            ) {
                battle = null
                continue
            }
        }
        val result = try {
            api.obj(
                "POST",
                "/api/bosses/battles/$battleId/attack",
                JSONObject().put("operationId", op("combat-attack"))
            )
        } catch (error: ApiError) {
            if (error.status == 409 || error.status == 400) return finishFromGet(
                api,
                db,
                hub,
                battleId,
                bossId,
                label,
                "бой остановлен: $error",
                stopped
            )
            if (error.status == 429) {
                sleepMs(2000, stopped)
                battle = null
                continue
            }
            throw error
        }
        if (result.opt("success") == false) {
            val err = result.optString("error").ifBlank { "unknown" }
            if (err == "battle_finished" || err == "battle_not_active") {
                return finishFromGet(
                    api,
                    db,
                    hub,
                    battleId,
                    bossId,
                    label,
                    "бой остановлен: $err",
                    stopped
                )
            }
            logBattle("удар не прошёл: $err")
            result.obj("battle")?.let {
                battle = it
                receivedAt = System.currentTimeMillis()
                markBattleClock(it, receivedAt)
            }
            continue
        }
        val hit = result.optJSONArray("hits")?.optJSONObject(0)
        val dmg = hit?.opt("damage")
        val crit = if (hit?.optBoolean("critical") == true) " крит" else ""
        logBattle("$label: удар ${dmg ?: "?"}$crit")
        val done = result.obj("battle") ?: JSONObject()
        battle = done
        receivedAt = System.currentTimeMillis()
        markBattleClock(done, receivedAt)
        postBattle(label, done, null, playerId)
        val mode = if (invite == "none") "none" else invite
        if (mode != "none" && done.optString("status").let { it.isBlank() || it == "active" }) {
            val hp = done.n("bossHealth")
            val max = done.n("bossMaxHealth")
            if (hp != null && max != null && hp * 2 < max) {
                if (!toldStop) {
                    logBattle("У босса меньше половины здоровья ($hp/$max), приглашения прекращены")
                    toldStop = true
                }
            } else if (System.currentTimeMillis() >= gateAt) {
                if (sendInvites(api, battleId, mode)) gateAt = System.currentTimeMillis() + 31_000
                else gateAt = System.currentTimeMillis() + 2_000
            }
        }
        if (done.optString("status").isNotBlank() && done.optString("status") != "active") {
            return finish(
                api,
                db,
                hub,
                battleId,
                bossId,
                label,
                done.optString("status"),
                done,
                stopped
            )
        }
    }
}

private fun finishFromSettled(
    api: GameApi,
    db: DropDb,
    hub: BattleHub,
    battleId: String,
    bossId: Int,
    label: String,
    stopped: () -> Boolean,
): String? {
    val settled = hub.rewardPayload(battleId) ?: return null
    val status = settled.optString("status")
    if (status.isBlank() || status.equals("active", true)) return null
    return finish(api, db, hub, battleId, bossId, label, status, settled, stopped)
}

private fun finishFromGet(
    api: GameApi,
    db: DropDb,
    hub: BattleHub,
    battleId: String,
    bossId: Int,
    label: String,
    fallback: String,
    stopped: () -> Boolean,
): String {
    finishFromSettled(api, db, hub, battleId, bossId, label, stopped)?.let { return it }
    return try {
        val done = api.obj("GET", "/api/bosses/battles/$battleId")
        if (done.optString("status") == "active") fallback
        else finish(api, db, hub, battleId, bossId, label, done.optString("status"), done, stopped)
    } catch (_: ApiError) {
        fallback
    }
}

private fun hasStashIngredient(drops: JSONArray): Boolean {
    for (index in 0 until drops.length()) {
        if (drops.optJSONObject(index)?.optString("type") == "stash_ingredient") return true
    }
    return false
}

private fun grantedDropLabels(drops: JSONArray): List<String> {
    val labels = mutableListOf<String>()
    for (index in 0 until drops.length()) {
        val drop = drops.optJSONObject(index) ?: continue
        if (drop.has("granted") && (drop.isNull("granted") || !drop.optBoolean("granted"))) continue
        val name = drop.textOrNull("name") ?: continue
        val amount = drop.n("amount") ?: 1
        labels.add(if (amount > 1) "$name ×$amount" else name)
    }
    return labels
}

private fun JSONObject.textOrNull(key: String): String? {
    if (!has(key) || isNull(key)) return null
    val value = optString(key).trim()
    if (value.isEmpty() || value.equals("null", ignoreCase = true)) return null
    return value
}

private fun finish(
    api: GameApi,
    db: DropDb,
    hub: BattleHub,
    battleId: String,
    bossId: Int,
    label: String,
    status: String,
    battle: JSONObject,
    stopped: () -> Boolean,
): String {
    val settled = awaitSettled(hub, battleId, stopped)
    if (settled != null) EngineRuntime.player.noteFight(settled)
    val reward = settled?.optJSONObject("reward") ?: battle.optJSONObject("reward")
    val drops = reward?.optJSONArray("drops")
    val health = battle.n("bossHealth") ?: settled?.n("bossHealth")
    if (status.equals("won", true) || (health != null && health <= 0)) {
        db.recordKill(bossId)
        EngineRuntime.bridge.addSessionKill(bossId)
    }
    val noted = if (drops != null) db.applyReward(bossId, drops) else emptyList()
    if (drops != null && hasStashIngredient(drops)) {
        try {
            db.syncStash(api)
        } catch (error: Exception) {
            logBattle("Заначки не обновил: ${error.message ?: error.javaClass.simpleName}")
        }
    }
    if (noted.isNotEmpty()) {
        logBattle("В базе отмечено: ${noted.joinToString(", ")}")
        noteSessionDrops(label, noted)
    }
    val guaranteed = reward?.optJSONObject("guaranteed")
    val bits = mutableListOf<String>()
    fun addGain(key: String, title: String) {
        val value = guaranteed?.n(key) ?: return
        if (value > 0) bits.add("$title +$value")
    }
    addGain("experience", "опыт")
    addGain("gold", "монеты")
    addGain("pills", "пилюли")
    addGain("dollar", "баксы")
    val loot = drops?.let { grantedDropLabels(it) }.orEmpty()
    if (loot.isNotEmpty()) bits.add(loot.joinToString(", "))
    else if (noted.isNotEmpty()) bits.add(noted.joinToString(", "))
    else settled?.textOrNull("rewardReason")?.let { bits.add(it) }
    val detail = if (bits.isEmpty()) status else "$status, ${bits.joinToString(", ")}"
    logMain("Босс $label: бой закончен ($detail)")
    return "бой закончен: $detail"
}

private fun awaitSettled(hub: BattleHub, battleId: String, stopped: () -> Boolean): JSONObject? {
    hub.rewardPayload(battleId)?.let { return it }
    val deadline = System.currentTimeMillis() + 4_000
    while (System.currentTimeMillis() < deadline) {
        if (stopped()) throw Stopped()
        hub.waitEvent(battleId, 0.4)
        hub.rewardPayload(battleId)?.let { return it }
    }
    return null
}

private fun hold(
    api: GameApi,
    db: DropDb,
    hub: BattleHub,
    battleId: String,
    bossId: Int,
    label: String,
    battle: JSONObject,
    settings: () -> Settings,
    stopped: () -> Boolean,
): String? {
    logBattle("Здоровье 0, аптечки выключены, жду сигнала конца боя")
    hub.arm(battleId)
    var askAt = (parseUtc(battle.optString("expiresAtUtc"))
        ?: (System.currentTimeMillis() + 60_000)) + 2_000
    try {
        while (true) {
            if (settings().useMedkits) {
                logBattle("Аптечки включены, возвращаюсь в бой")
                return null
            }
            if (hub.takeResync(battleId) || hub.takeBlocked(battleId)) {
                val found = finishFromGet(api, db, hub, battleId, bossId, label, "", stopped)
                if (!found.startsWith("бой остановлен") && found.isNotBlank() && "active" !in found) return found
            }
            val event = hub.waitEvent(battleId, 0.5)
            if (event != null) {
                val settled = hub.rewardPayload(battleId) ?: awaitSettled(hub, battleId, stopped)
                if (settled != null) {
                    val status = settled.optString("status").ifBlank { "won" }
                    return finish(
                        api, db, hub, battleId, bossId, label, status, settled, stopped
                    )
                }
                val found = finishFromGet(api, db, hub, battleId, bossId, label, "", stopped)
                if (found.contains("бой закончен")) return found
            }
            if (System.currentTimeMillis() < askAt) continue
            logBattle("Спрашиваю результат боя")
            val found = finishFromGet(api, db, hub, battleId, bossId, label, "", stopped)
            if (found.contains("бой закончен")) return found
            askAt = System.currentTimeMillis() + 30_000
        }
    } finally {
        hub.leave(battleId)
    }
}

private fun inBattle(battle: JSONObject, playerId: Int): Boolean {
    val status = battle.optString("status")
    if (status.isNotBlank() && status != "active") return false
    val people = battle.optJSONArray("participants") ?: return true
    if (people.length() == 0) return true
    for (i in 0 until people.length()) {
        if (people.optJSONObject(i)?.optInt("playerId") == playerId) return true
    }
    return false
}

/**
 * Сколько мс ещё нельзя бить.
 * Кулдаун — cooldownUntilUtc минус текущие серверные часы (хаб serverTimeUtc
 * и HTTP-снимки боя), не минус часы телефона.
 * retryAfterMilliseconds только если сервер не прислал сам кулдаун.
 */
private fun retryWaitMs(battle: JSONObject, receivedAt: Long): Long {
    val now = System.currentTimeMillis()
    val until = cooldownUntil(battle)
    if (until != null) return (until - ServerClock.now(now)).coerceAtLeast(0)
    if (battle.has("retryAfterMilliseconds") && !battle.isNull("retryAfterMilliseconds")) {
        return (receivedAt + battle.optLong("retryAfterMilliseconds", 0L) - now).coerceAtLeast(0)
    }
    return 0
}

private fun waitAttack(battle: JSONObject, receivedAt: Long, stopped: () -> Boolean) {
    while (true) {
        val wait = retryWaitMs(battle, receivedAt)
        if (wait <= 0) return
        sleepMs(wait.coerceAtMost(200), stopped)
    }
}

private fun cooldownUntil(battle: JSONObject): Long? =
    parseUtc(battle.optString("cooldownUntilUtc")) ?: parseUtc(battle.obj("cooldown")?.optString("untilUtc"))

private fun waitCooldown(battle: JSONObject, stopped: () -> Boolean) {
    val receivedAt = System.currentTimeMillis()
    markBattleClock(battle, receivedAt)
    waitAttack(battle, receivedAt, stopped)
}

private fun markBattleClock(battle: JSONObject?, receivedAt: Long) {
    ServerClock.note(parseUtc(battle?.optString("serverTimeUtc")), receivedAt)
}

private fun drinkOnce(
    api: GameApi,
    battleId: String,
    battle: JSONObject,
    medkits: Medkits,
    snap: Settings,
    delayMin: Long,
    delayMax: Long,
    stopped: () -> Boolean,
): Boolean {
    medkits.bind(snap.medkitType)
    if (medkits.left == null) {
        val bag = api.obj("GET", "/api/me/bag")
        var found = 0
        val items = bag.optJSONArray("combatItems") ?: JSONArray()
        for (i in 0 until items.length()) {
            val item = items.optJSONObject(i) ?: continue
            if (item.optString("type") == medkits.type) found = item.n("quantity") ?: 0
        }
        medkits.left = found
        logBattle("Аптечки в сумке: $found")
    }
    if ((medkits.left ?: 0) <= 0) {
        if (!snap.buyMedkits) {
            logBattle("Аптечки закончились, докупка выключена")
            return false
        }
        val amount = snap.buyQuantity.coerceIn(1, 100)
        val currency = normalizeMedkitCurrency(snap.medkitCurrency)
        logBattle("Аптечки закончились, покупаю $amount за ${medkitCurrencyLabel(currency)}")
        val bought = api.obj(
            "POST",
            "/api/me/bag/combat-items/buy",
            JSONObject().put("type", medkits.type).put("currency", currency).put("quantity", amount)
                .put("operationId", op()),
        )
        if (bought.opt("success") == false) {
            logBattle("не купил аптечку: ${bought.optString("error")}")
            return false
        }
        medkits.remember(bought.obj("item")?.n("quantity") ?: bought.n("quantityPurchased"))
    }
    val used = try {
        api.obj(
            "POST",
            "/api/bosses/battles/$battleId/items/use",
            JSONObject().put("type", medkits.type).put("operationId", op("combat-item-use")),
        )
    } catch (error: ApiError) {
        if (error.status == 429) {
            sleepMs(2000, stopped)
            return false
        }
        logBattle("аптечка не сработала: $error")
        return false
    }
    if (used.opt("success") == false) {
        logBattle("аптечка не сработала: ${used.optString("error")}")
        medkits.left = 0
        return false
    }
    val item = used.obj("itemResult")
    medkits.remember(item?.n("quantity"))
    logBattle("Аптечка +${item?.n("healthRestored") ?: "?"}, осталось ${medkits.left}")
    waitCooldown(used.obj("battle") ?: battle, stopped)
    return true
}

fun repairIfBroken(
    api: GameApi,
    stopped: () -> Boolean,
    log: (String) -> Unit = ::logBattle,
): Boolean {
    val payload = api.obj("GET", "/api/clothing/by-category/1")
    val items = payload.optJSONArray("items") ?: return true
    var weapon: JSONObject? = null
    for (i in 0 until items.length()) {
        val item = items.optJSONObject(i) ?: continue
        if (item.optBoolean("equipped")) weapon = item
    }
    val worn = weapon ?: return true
    val dura = worn.obj("durability") ?: return true
    if (!dura.optBoolean("isBroken")) return true
    val id = worn.n("weaponId") ?: return false
    log("Чиню ${worn.optString("name")} #$id перед боем")
    val result = api.obj(
        "POST",
        "/api/weapons/repair",
        JSONObject().put("weaponId", id).put("operationId", op())
    )
    if (result.opt("success") == false || result.obj("durability")
            ?.optBoolean("isBroken") == true
    ) {
        log("не починил оружие")
        return false
    }
    log("Починил оружие")
    return true
}

private fun sendInvites(api: GameApi, battleId: String, mode: String): Boolean {
    if (mode == "none") return true
    if (mode == "clan") {
        logBattle("Приглашения соклановцам в этом цикле пока как «все друзья» не зову: списка клана в приложении ещё нет")
        return true
    }
    logBattle("Приглашаю друзей в бой")
    return try {
        val sent = api.obj(
            "POST",
            "/api/bosses/battles/$battleId/invitations/bulk",
            JSONObject().put("operationId", op()).put("onlyAvailable", true)
                .put("onlyOnline", true),
        )
        if (sent.opt("success") == false) {
            logBattle("не пригласил друзей: ${sent.optString("error")}")
            true
        } else {
            logBattle("Пригласил ${sent.optInt("invitedCount")}, пропустил ${sent.optInt("skippedCount")}")
            true
        }
    } catch (error: ApiError) {
        if (error.status == 429) false else {
            logBattle("не пригласил друзей: $error")
            true
        }
    }
}

