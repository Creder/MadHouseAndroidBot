package madhouse.bot.engine.domain

import madhouse.bot.data.DiceSettings
import madhouse.bot.data.JsonFiles
import madhouse.bot.engine.network.ApiError
import madhouse.bot.engine.network.GameApi
import madhouse.bot.engine.network.Stopped
import madhouse.bot.engine.network.op
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.time.LocalDate

/** Игра в кости — раз в календарные сутки: старт движка и после полуночи (локальное время). */
fun ensureDailyDice(
    api: GameApi,
    settings: DiceSettings,
    configFile: File,
    delayMin: Long,
    delayMax: Long,
    stopped: () -> Boolean,
    dayTracker: () -> LocalDate?,
    onDayTracked: (LocalDate) -> Unit,
) {
    if (!settings.enabled) return
    if (!settings.freePlay && !settings.paidPlay) return
    val today = LocalDate.now()
    if (dayTracker() == today) return
    runDice(api, settings, configFile, delayMin, delayMax, stopped)
    onDayTracked(today)
}

fun runDice(
    api: GameApi,
    settings: DiceSettings,
    configFile: File,
    delayMin: Long,
    delayMax: Long,
    stopped: () -> Boolean,
) {
    if (!settings.enabled) return
    if (!settings.freePlay && !settings.paidPlay) return
    logDice("Кости: проверяю доступные игры")
    var hub = fetchDice(api)
    val priorities = settings.priorityCombos
    val knownCombos = rewardCombos(hub)
    resumeActiveDice(api, hub, priorities, knownCombos, delayMin, delayMax, stopped)?.let {
        hub = it
    }
    if (settings.freePlay) {
        while (freeAvailable(hub)) {
            if (stopped()) throw Stopped()
            val round =
                playDiceRound(api, priorities, knownCombos, delayMin, delayMax, stopped) ?: break
            hub = round.hub ?: break
            if (!round.collected) break
            diceThrottle(delayMin, delayMax, stopped)
        }
    }
    if (settings.paidPlay) {
        while (readDicePaidCount(configFile) > 0) {
            if (stopped()) throw Stopped()
            hub = fetchDice(api)
            resumeActiveDice(
                api,
                hub,
                priorities,
                knownCombos,
                delayMin,
                delayMax,
                stopped
            )?.let { hub = it }
            if (freeAvailable(hub)) {
                logDice("Кости: есть бесплатная игра — платные по счётчику не тратим")
                break
            }
            if (!paidStartAvailable(hub)) {
                logDice("Кости: платный старт недоступен")
                break
            }
            val round =
                playDiceRound(api, priorities, knownCombos, delayMin, delayMax, stopped) ?: break
            hub = round.hub ?: break
            if (!round.collected) break
            val left = decrementDicePaidCount(configFile)
            logDice("Кости: платная игра сыграна, в настройках осталось $left")
            diceThrottle(delayMin, delayMax, stopped)
        }
    }
}

/** Пауза между шагами; если в конфиге extra_delay_ms нулевой — дефолт ~1.2–2 с. */
private fun diceThrottle(delayMin: Long, delayMax: Long, stopped: () -> Boolean) {
    val (min, max) = diceDelayBounds(delayMin, delayMax)
    extraDelay(min, max, stopped)
}

private fun diceDelayBounds(delayMin: Long, delayMax: Long): Pair<Long, Long> {
    if (delayMax > 0) {
        val min = delayMin.coerceAtLeast(0)
        val max = delayMax.coerceAtLeast(min)
        return min to max
    }
    return 1_200L to 2_000L
}

private fun waitDiceRateLimit(error: ApiError, stopped: () -> Boolean) {
    val wait = ((error.payload as? JSONObject)?.optDouble("retryAfterSeconds", 5.0) ?: 5.0) * 1000
    logDice("Кости: слишком много запросов, жду ${wait.toLong() / 1000} с")
    sleepMs(wait.toLong().coerceAtLeast(2_000), stopped)
}

private fun readDicePaidCount(configFile: File): Int {
    if (!configFile.isFile) return 0
    return try {
        val dice = JSONObject(configFile.readText(Charsets.UTF_8)).optJSONObject("dice")
        dice?.optInt("paid_count", 0)?.coerceAtLeast(0) ?: 0
    } catch (_: Exception) {
        0
    }
}

private fun decrementDicePaidCount(configFile: File): Int {
    val root = try {
        if (configFile.isFile) JSONObject(configFile.readText(Charsets.UTF_8)) else JSONObject()
    } catch (_: Exception) {
        JSONObject()
    }
    val dice = root.optJSONObject("dice") ?: JSONObject()
    val next = (dice.optInt("paid_count", 0) - 1).coerceAtLeast(0)
    dice.put("paid_count", next)
    root.put("dice", dice)
    JsonFiles.writeJson(configFile, root)
    return next
}

private fun paidStartAvailable(hub: JSONObject): Boolean {
    val cost = hub.optJSONObject("nextStartCost") ?: return false
    return cost.optString("currency") == "dollar" && (cost.optInt("amount", 0) > 0)
}

private fun fetchDice(api: GameApi): JSONObject =
    api.obj("GET", "/api/dice-game")

private fun freeAvailable(hub: JSONObject): Boolean =
    hub.optJSONObject("freeStart")?.optBoolean("available") == true

private fun rewardCombos(hub: JSONObject): Set<String> {
    val rows = hub.optJSONArray("rewards") ?: JSONArray()
    val out = mutableSetOf<String>()
    for (i in 0 until rows.length()) {
        val combo = rows.optJSONObject(i)?.optString("combination").orEmpty()
        if (combo.isNotBlank()) out.add(combo)
    }
    return out
}

private fun activeGame(hub: JSONObject): JSONObject? {
    for (key in listOf("activeGame", "active_game", "currentGame", "game")) {
        val node = hub.optJSONObject(key) ?: continue
        if (looksLikeDiceGame(node)) return node
    }
    return null
}

private fun looksLikeDiceGame(node: JSONObject): Boolean {
    if (node.optString("gameId").isNotBlank()) return true
    val status = node.optString("status").lowercase()
    return status == "active" || status == "inprogress" || status == "in_progress" || (node.optJSONArray("dice")?.length() ?: 0) > 0
}

private fun gameFromPayload(payload: Any?): JSONObject? {
    val root = payload as? JSONObject ?: return null
    for (key in listOf("game", "activeGame", "active_game", "currentGame")) {
        val node = root.optJSONObject(key) ?: continue
        if (looksLikeDiceGame(node)) return node
    }
    return null
}

private fun isActiveGameError(payload: Any?): Boolean {
    val root = payload as? JSONObject ?: return false
    val error = root.optString("error").lowercase()
    return error.contains("active game") || error.contains("active_game")
}

private data class DiceRoundResult(val hub: JSONObject?, val collected: Boolean)

/** Завершить игру с GET /api/dice-game (без нового start). */
private fun resumeActiveDice(
    api: GameApi,
    hub: JSONObject,
    priorities: Set<String>,
    knownCombos: Set<String>,
    delayMin: Long,
    delayMax: Long,
    stopped: () -> Boolean,
): JSONObject? {
    val active = activeGame(hub) ?: return null
    logDice("Кости: есть незавершённая игра, добираю награду")
    return finishDiceGame(api, active, priorities, knownCombos, delayMin, delayMax, stopped).hub
}

private fun playDiceRound(
    api: GameApi,
    priorities: Set<String>,
    knownCombos: Set<String>,
    delayMin: Long,
    delayMax: Long,
    stopped: () -> Boolean,
): DiceRoundResult? {
    var hub = fetchDice(api)
    activeGame(hub)?.let { active ->
        logDice("Кости: активная игра на сервере")
        return finishDiceGame(api, active, priorities, knownCombos, delayMin, delayMax, stopped)
    }
    diceThrottle(delayMin, delayMax, stopped)
    val started = try {
        api.obj("POST", "/api/dice-game/start", JSONObject().put("operationId", op("dice-start")))
    } catch (error: ApiError) {
        if (error.status == 429) {
            waitDiceRateLimit(error, stopped)
            return playDiceRound(api, priorities, knownCombos, delayMin, delayMax, stopped)
        }
        if (error.status == 409 || isActiveGameError(error.payload)) {
            hub = fetchDice(api)
            val active = activeGame(hub) ?: gameFromPayload(error.payload)
            if (active != null) {
                logDice("Кости: 409 — продолжаю активную игру")
                return finishDiceGame(
                    api,
                    active,
                    priorities,
                    knownCombos,
                    delayMin,
                    delayMax,
                    stopped
                )
            }
        }
        logDice("Кости: не начал — $error")
        return null
    }
    if (started.optString("error") == "rate_limit_exceeded") {
        val wait = started.optDouble("retryAfterSeconds", 5.0) * 1000
        sleepMs(wait.toLong().coerceAtLeast(2_000), stopped)
        return playDiceRound(api, priorities, knownCombos, delayMin, delayMax, stopped)
    }
    if (started.opt("success") == false) {
        if (isActiveGameError(started)) {
            hub = fetchDice(api)
            activeGame(hub)?.let { active ->
                return finishDiceGame(
                    api,
                    active,
                    priorities,
                    knownCombos,
                    delayMin,
                    delayMax,
                    stopped
                )
            }
        }
        logDice("Кости: ${started.optString("error")}")
        return null
    }
    val game = started.optJSONObject("game") ?: return DiceRoundResult(fetchDice(api), false)
    return finishDiceGame(api, game, priorities, knownCombos, delayMin, delayMax, stopped)
}

private fun finishDiceGame(
    api: GameApi,
    game: JSONObject,
    priorities: Set<String>,
    knownCombos: Set<String>,
    delayMin: Long,
    delayMax: Long,
    stopped: () -> Boolean,
): DiceRoundResult {
    var state = game
    val gameId = state.optString("gameId")
    if (gameId.isBlank()) {
        logDice("Кости: нет gameId у активной игры")
        return DiceRoundResult(fetchDice(api), false)
    }
    var dice = diceValues(state)
    logDice("Кости: выпало ${dice.joinToString("-")}")
    val interested = priorities.intersect(knownCombos)
    while ((state.optInt("rerollsRemaining", 0) > 0) && interested.isNotEmpty()) {
        if (matchesPriority(dice, interested)) break
        val position = pickReroll(dice, interested) ?: break
        diceThrottle(delayMin, delayMax, stopped)
        val rerolled = try {
            api.obj(
                "POST",
                "/api/dice-game/$gameId/reroll",
                JSONObject().put("position", position).put("operationId", op("dice-reroll")),
            )
        } catch (error: ApiError) {
            if (error.status == 429) {
                waitDiceRateLimit(error, stopped)
                continue
            }
            logDice("Кости: переброс — $error")
            break
        }
        if (rerolled.opt("success") == false) break
        state = rerolled.optJSONObject("game") ?: state
        dice = diceValues(state)
        logDice("Кости: переброс #$position → ${dice.joinToString("-")}")
        if (stopped()) throw Stopped()
    }
    diceThrottle(delayMin, delayMax, stopped)
    val collected = try {
        api.obj(
            "POST",
            "/api/dice-game/$gameId/collect",
            JSONObject().put("operationId", op("dice-collect")),
        )
    } catch (error: ApiError) {
        if (error.status == 429) {
            waitDiceRateLimit(error, stopped)
            return finishDiceGame(api, state, priorities, knownCombos, delayMin, delayMax, stopped)
        }
        logDice("Кости: не забрал — $error")
        return DiceRoundResult(fetchDice(api), false)
    }
    if (collected.opt("success") == false) {
        logDice("Кости: collect — ${collected.optString("error")}")
        return DiceRoundResult(fetchDice(api), false)
    }
    val reward = collected.optJSONObject("game")?.optJSONObject("reward")
        ?: collected.optJSONObject("reward")
    val combo = reward?.jsonString("combination")
    val bucks = reward?.optInt("dollar", 0)?.takeIf { it > 0 }
        ?: reward?.optInt("dollars", 0)?.takeIf { it > 0 }
        ?: 0
    val detail = when {
        combo != null -> "комбинация $combo"
        bucks > 0 -> "баксы +$bucks"
        else -> "без комбинации"
    }
    logDice("Кости: итог — $detail")
    diceThrottle(delayMin, delayMax, stopped)
    return DiceRoundResult(fetchDice(api), true)
}

private fun diceValues(game: JSONObject): IntArray {
    val raw = game.optJSONArray("dice") ?: JSONArray()
    return IntArray(raw.length()) { raw.optInt(it, 1) }
}

private fun comboKeys(dice: IntArray): Set<String> {
    val counts = dice.toList().groupingBy { it }.eachCount()
    val keys = mutableSetOf<String>()
    for ((face, count) in counts) {
        val digit = face.toString()
        if (count >= 2) keys.add(digit.repeat(2))
        if (count >= 3) keys.add(digit.repeat(3))
    }
    return keys
}

private fun matchesPriority(dice: IntArray, priorities: Set<String>): Boolean =
    comboKeys(dice).any { it in priorities }

/** null / JSON null / пустая строка → null (не логировать «null» как комбо). */
private fun JSONObject.jsonString(key: String): String? {
    if (!has(key) || isNull(key)) return null
    return optString(key).trim().takeIf { it.isNotEmpty() && !it.equals("null", ignoreCase = true) }
}

private fun pickReroll(dice: IntArray, priorities: Set<String>): Int? {
    for (position in 1..dice.size) {
        for (face in 1..6) {
            val copy = dice.copyOf()
            copy[position - 1] = face
            if (matchesPriority(copy, priorities)) return position
        }
    }
    return null
}