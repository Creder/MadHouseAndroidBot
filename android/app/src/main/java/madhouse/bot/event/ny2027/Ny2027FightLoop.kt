package madhouse.bot.event.ny2027

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import madhouse.bot.data.BotConfig
import madhouse.bot.data.JsonConfig
import madhouse.bot.engine.EngineRuntime
import madhouse.bot.engine.domain.logEvent
import madhouse.bot.engine.domain.parseUtc
import madhouse.bot.engine.domain.repairIfBroken
import madhouse.bot.engine.network.ApiError
import madhouse.bot.engine.network.GameApi
import madhouse.bot.engine.network.Stopped
import madhouse.bot.engine.network.op
import madhouse.bot.event.EventCoroutineLoop
import madhouse.bot.event.EventFightSettings
import madhouse.bot.event.EventRouter
import madhouse.bot.event.EventSnapshot
import org.json.JSONObject
import java.io.File

private const val attackPauseMs = 2_000L
private const val rateLimitPauseMs = 2_000L
private const val rewardPollMs = 900L

internal class Ny2027FightLoop(
    private val filesDir: File,
    private val stopped: () -> Boolean,
) : EventCoroutineLoop {
    private var toldIdle = ""

    override suspend fun run(api: GameApi) {
        while (!stopped()) {
            try {
                turn(api)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Stopped) {
                break
            } catch (error: Exception) {
                logEvent("эвент: ${error.message ?: error.javaClass.simpleName}")
                delay(8_000)
            }
        }
        EngineRuntime.event.clearFight()
    }

    private suspend fun turn(api: GameApi) {
        val settings = loadSettings()
        val snapshot = refresh(api)
        if (!settings.enabled) {
            EngineRuntime.event.clearFight()
            delay(4_000)
            return
        }
        if (snapshot.eventId.isNotBlank() && EventRouter.moduleFor(snapshot.eventId) == null) {
            note(snapshot.error.ifBlank { "Эвент ${snapshot.eventId} не поддерживается ботом" })
            delay(15_000)
            return
        }
        if (!snapshot.active || snapshot.eventId.isBlank()) {
            note(snapshot.error.ifBlank { "Сейчас нет активного эвента" })
            delay(15_000)
            return
        }
        if (snapshot.surrendered) {
            note("Санта: в этом окне уже была сдача, жду следующий бой")
            delay(10_000)
            return
        }
        val fightId = snapshot.fightId
        if (fightId.isNotBlank() && (snapshot.fightStatus == "active" || snapshot.fightStatus == "won")) {
            play(api, snapshot.eventId, fightId)
            return
        }
        if (snapshot.floorBattleActive) {
            note("Санта: сначала закончится бой с боссом на этаже")
            delay(5_000)
            return
        }
        if (!repairIfBroken(api, stopped) { logEvent(it) }) {
            delay(8_000)
            return
        }
        val santa = api.obj("GET", santaPath(snapshot.eventId))
        publishSanta(santa)
        val joinable = santa.optString("joinableFightId").trim()
        val body = JSONObject()
            .put("expectedEvil", santa.optBoolean("evil"))
            .put("operationId", op("event-join"))
        if (joinable.isNotBlank()) body.put("joinableFightId", joinable) else body.put("joinableFightId", JSONObject.NULL)
        val joined = try {
            api.obj("POST", santaPath(snapshot.eventId) + "/fights", body)
        } catch (error: ApiError) {
            if (error.status == 429) {
                delay(rateLimitPauseMs)
                return
            }
            note("Санта: не вошёл: ${error.message ?: "ошибка"}")
            delay(6_000)
            return
        }
        if (joined.opt("success") == false) {
            note("Санта: не вошёл: ${joined.optString("error").ifBlank { joined.optString("reason").ifBlank { "отказ" } }}")
            delay(6_000)
            return
        }
        val startedId = joined.optString("fightId").trim()
        if (startedId.isBlank()) {
            note("Санта: сервер не вернул бой")
            delay(6_000)
            return
        }
        toldIdle = ""
        logEvent("${ny2027BossTitle(joined.optBoolean("evil"))}: вошёл в бой")
        play(api, snapshot.eventId, startedId, joined)
    }

    private suspend fun play(api: GameApi, eventId: String, fightId: String, seed: JSONObject? = null) {
        if (!repairIfBroken(api, stopped) { logEvent(it) }) {
            delay(8_000)
            return
        }
        var fight = seed ?: api.obj("GET", fightPath(eventId, fightId))
        publishFight(fight)
        var toldHeal = ""
        var toldStop = false
        while (!stopped()) {
            if (!loadSettings().enabled && !toldStop) {
                toldStop = true
                logEvent("${ny2027BossTitle(fight.optBoolean("evil"))}: галочка снята, доигрываю текущий бой")
            }
            val status = fight.optString("status")
            if (status == "won") {
                finish(api, eventId, fightId, fight)
                return
            }
            if (status.isNotBlank() && status != "active") {
                finish(api, eventId, fightId, fight)
                return
            }
            if (fight.optLong("playerHealth", 1L) <= 0L) {
                val healed = heal(api, eventId, fightId, fight, toldHeal)
                toldHeal = healed.second
                if (healed.first != null) {
                    fight = healed.first!!
                    publishFight(fight)
                    continue
                }
                delay(2_000)
                fight = refreshFight(api, eventId, fightId) ?: return
                publishFight(fight)
                continue
            }
            waitReady(fight)
            val started = System.currentTimeMillis()
            val struck = try {
                api.obj(
                    "POST",
                    fightPath(eventId, fightId) + "/actions",
                    JSONObject().put("type", "attack").put("operationId", op("event-attack")),
                )
            } catch (error: ApiError) {
                if (error.status == 429) {
                    delay(rateLimitPauseMs)
                    fight = refreshFight(api, eventId, fightId) ?: return
                    continue
                }
                if (error.status == 409 || error.status == 400) {
                    fight = refreshFight(api, eventId, fightId) ?: return
                    continue
                }
                throw error
            }
            if (struck.opt("success") == false) {
                val reason = struck.optString("reason").ifBlank { struck.optString("error") }
                if (reason.contains("broken", ignoreCase = true) ||
                    reason.contains("repair", ignoreCase = true) ||
                    reason.contains("durability", ignoreCase = true)
                ) {
                    if (repairIfBroken(api, stopped) { logEvent(it) }) continue
                }
                logEvent("${ny2027BossTitle(fight.optBoolean("evil"))}: удар не прошёл: ${reason.ifBlank { "отказ" }}")
                fight = refreshFight(api, eventId, fightId) ?: return
                continue
            }
            fight = struck
            publishFight(fight)
            logAttack(fight)
            val spent = System.currentTimeMillis() - started
            val pause = (fight.optLong("attackCooldownMs", attackPauseMs) - spent).coerceAtLeast(0L)
            if (pause > 0) delay(pause)
        }
        throw Stopped()
    }

    private suspend fun heal(
        api: GameApi,
        eventId: String,
        fightId: String,
        fight: JSONObject,
        told: String,
    ): Pair<JSONObject?, String> {
        val counts = fight.optJSONObject("counts")
        val full = counts?.optInt("heal_full", 0) ?: 0
        val ten = counts?.optInt("heal_10", 0) ?: 0
        val type = when {
            full > 0 -> "heal_full"
            ten > 0 -> "heal_10"
            else -> ""
        }
        val name = ny2027BossTitle(fight.optBoolean("evil"))
        if (type.isBlank()) {
            if (told != "none") logEvent("$name: здоровье 0, аптечек нет")
            return null to "none"
        }
        val used = try {
            api.obj(
                "POST",
                fightPath(eventId, fightId) + "/actions",
                JSONObject().put("type", type).put("operationId", op("event-heal")),
            )
        } catch (error: ApiError) {
            if (error.status == 429) {
                delay(rateLimitPauseMs)
                return null to told
            }
            logEvent("$name: аптечка не сработала: ${error.message ?: "ошибка"}")
            return null to told
        }
        if (used.opt("success") == false) {
            logEvent("$name: аптечка не сработала: ${used.optString("reason").ifBlank { "отказ" }}")
            return null to told
        }
        val restored = used.optLong("healthRestored", used.optJSONObject("action")?.optLong("healthRestored", 0L) ?: 0L)
        val label = if (type == "heal_full") "полная аптечка" else "аптечка 10%"
        logEvent("$name: $label, здоровье +$restored")
        return used to ""
    }

    private suspend fun finish(api: GameApi, eventId: String, fightId: String, start: JSONObject) {
        var fight = start
        val name = ny2027BossTitle(fight.optBoolean("evil"))
        val status = fight.optString("status")
        if (status == "won") {
            EngineRuntime.event.addSessionKill()
            logEvent("$name: победа, свой урон ${fight.optLong("damageDealt", 0L)}")
            var waits = 0
            while (!stopped() && fight.optJSONObject("receipt") == null && waits < 20) {
                delay(rewardPollMs)
                fight = refreshFight(api, eventId, fightId) ?: break
                waits++
            }
            val receipt = fight.optJSONObject("receipt")
            publishFight(fight)
            if (receipt != null) {
                Ny2027Progress.recordReceipt(filesDir, EngineRuntime.event.snapshot.value.bonusResetsAt, receipt)
                refresh(api)
                logEvent("$name: награда ${ny2027RewardLine(receipt)}")
            } else {
                logEvent("$name: награду ещё не отдали")
            }
        } else {
            logEvent("$name: бой закончился, статус ${status.ifBlank { "неизвестен" }}")
        }
        EngineRuntime.event.clearFight()
        refresh(api)
        delay(1_500)
    }

    private suspend fun refresh(api: GameApi): EventSnapshot = EventRouter.refreshEvent(api, filesDir)

    private fun publishSanta(santa: JSONObject) {
        val next = EngineRuntime.event.snapshot.value.withSantaDossier(santa).withNy2027BonusProgress(filesDir)
        EngineRuntime.event.publish(next)
    }

    private fun publishFight(fight: JSONObject) {
        val next = EngineRuntime.event.snapshot.value.withSantaFight(fight)
        EngineRuntime.event.publish(next)
        val name = ny2027BossTitle(next.evil)
        val hp = if (next.bossMaxHealth > 0) "${next.bossHealth}/${next.bossMaxHealth}" else next.bossHealth.toString()
        EngineRuntime.event.publishFight("Эвент · $name · $hp", "Эвент · бой · $name")
    }

    private suspend fun refreshFight(api: GameApi, eventId: String, fightId: String): JSONObject? {
        return try {
            api.obj("GET", fightPath(eventId, fightId))
        } catch (error: ApiError) {
            logEvent("Санта: бой не прочитал: ${error.message ?: "ошибка"}")
            null
        }
    }

    private suspend fun waitReady(fight: JSONObject) {
        val readyAt = parseUtc(fight.optString("readyAt")) ?: return
        val wait = readyAt - System.currentTimeMillis()
        if (wait > 0) delay(wait.coerceAtMost(5_000L))
    }

    private fun logAttack(fight: JSONObject) {
        val action = fightLastAction(fight)
        val damage = action?.optLong("playerDamage", 0L) ?: 0L
        val incoming = action?.optLong("incoming", 0L) ?: 0L
        val crit = action?.optBoolean("critical") == true
        val name = ny2027BossTitle(fight.optBoolean("evil"))
        val critText = if (crit) ", крит" else ""
        logEvent(
            "$name: удар $damage$critText, входящий $incoming, " +
                "HP ${fight.optLong("playerHealth", 0L)}/${fight.optLong("maxHealth", 0L)}, " +
                "босс ${fight.optLong("bossHealth", 0L)}/${fight.optLong("bossMaxHealth", 0L)}",
        )
    }

    private fun note(text: String) {
        if (text == toldIdle) return
        toldIdle = text
        logEvent(text)
    }

    private fun loadSettings(): EventFightSettings {
        val file = File(filesDir, BotConfig.FILE_NAME)
        val root = if (!file.isFile) JSONObject() else JSONObject(file.readText(Charsets.UTF_8))
        return JsonConfig.parseEventSettings(root)
    }
}

private fun fightLastAction(fight: JSONObject): JSONObject? {
    val list = fight.optJSONArray("actions")
    if (list != null && list.length() > 0) {
        for (index in list.length() - 1 downTo 0) {
            val row = list.optJSONObject(index) ?: continue
            if (row.optString("type") == "attack") return row
        }
    }
    return fight.optJSONObject("action")
}