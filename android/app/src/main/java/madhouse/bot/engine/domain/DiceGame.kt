package madhouse.bot.engine.domain

import madhouse.bot.data.DiceSettings
import madhouse.bot.data.JsonFiles
import madhouse.bot.engine.EngineRuntime
import madhouse.bot.engine.network.ApiError
import madhouse.bot.engine.network.GameApi
import madhouse.bot.engine.network.Stopped
import madhouse.bot.engine.network.op
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.time.LocalDate

/**
 * Бесплатная игра — раз в сутки. Платные не ждут этот проход: как только бесплатная
 * уже сыграна, счётчик баксов тратится сразу. Если бесплатная ещё доступна, она
 * играется отдельно и paid_count не уменьшает.
 */
fun ensureDailyDice(
    api: GameApi,
    settings: DiceSettings,
    configFile: File,
    delayMin: Long,
    delayMax: Long,
    stopped: () -> Boolean,
    dayTracker: () -> LocalDate?,
    onDayTracked: (LocalDate) -> Unit,
    paidGate: PaidAttemptGate,
) {
    if (!settings.enabled) return
    if (!settings.freePlay && !settings.paidPlay) return
    val today = LocalDate.now()
    val freeDue = settings.freePlay && dayTracker() != today
    val paidLeft = if (settings.paidPlay) readDicePaidCount(configFile) else 0
    if (!freeDue && !paidGate.allows(paidLeft)) return
    runDice(api, settings, configFile, delayMin, delayMax, stopped)
    if (freeDue) onDayTracked(today)
    if (settings.paidPlay) paidGate.note(paidLeft, readDicePaidCount(configFile))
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
    setEngineActivity("Казино · кости")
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
        logDice("Кости: платные игры, в счётчике ${readDicePaidCount(configFile)}")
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
                logDice("Кости: бесплатная ещё есть — играю её, счётчик не уменьшаю")
                val freeRound =
                    playDiceRound(api, priorities, knownCombos, delayMin, delayMax, stopped) ?: break
                hub = freeRound.hub ?: break
                if (!freeRound.collected) break
                diceThrottle(delayMin, delayMax, stopped)
                continue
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

private fun fetchDice(api: GameApi): JSONObject {
    val hub = api.obj("GET", "/api/dice-game")
    EngineRuntime.casino.publishDice(hub)
    return hub
}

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
    EngineRuntime.player.noteFight(started)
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
    while (interested.isNotEmpty()) {
        val left = state.optInt("rerollsRemaining", 0).coerceAtLeast(0)
        if (left <= 0) break
        val allowed = rerollablePositions(state, dice.size)
        when (val choice = chooseReroll(dice, interested, left, allowed)) {
            is RerollChoice.Throw -> {
                val position = choice.position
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
                val still = state.optInt("rerollsRemaining", 0).coerceAtLeast(0)
                logDice("Кости: переброс #$position → ${dice.joinToString("-")}, осталось $still")
                if (still >= left) break
                if (stopped()) throw Stopped()
            }
            RerollChoice.Take -> {
                if (bestHeldCombo(dice, interested) == null) {
                    logDice(
                        "Кости: ${dice.joinToString("-")}, перебросов $left — " +
                            "приоритет за оставшиеся попытки не собрать",
                    )
                }
                break
            }
        }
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
    EngineRuntime.player.noteFight(collected)
    logDice("Кости: итог — $detail")
    diceThrottle(delayMin, delayMax, stopped)
    return DiceRoundResult(fetchDice(api), true)
}

private fun diceValues(game: JSONObject): IntArray {
    val raw = game.optJSONArray("dice") ?: JSONArray()
    return IntArray(raw.length()) { raw.optInt(it, 1) }
}

/** null / JSON null / пустая строка → null (не логировать «null» как комбо). */
private fun JSONObject.jsonString(key: String): String? {
    if (!has(key) || isNull(key)) return null
    return optString(key).trim().takeIf { it.isNotEmpty() && !it.equals("null", ignoreCase = true) }
}

private data class FaceCombo(val face: Int, val count: Int)

private fun parseFaceCombo(combo: String): FaceCombo? {
    if (combo.length < 2) return null
    val face = combo[0].digitToIntOrNull() ?: return null
    if (face !in 1..6 || combo.any { it != combo[0] }) return null
    return FaceCombo(face, combo.length)
}

private fun rerollsToCombo(dice: IntArray, combo: FaceCombo): Int {
    val have = dice.count { it == combo.face }
    return (combo.count - have).coerceAtLeast(0)
}

private sealed class RerollChoice {
    data class Throw(val position: Int) : RerollChoice()
    data object Take : RerollChoice()
}

/** Позиции из game.rerollablePositions. Если поля нет — можно бросать любую кость. */
private fun rerollablePositions(game: JSONObject, diceCount: Int): Set<Int> {
    if (!game.has("rerollablePositions")) return (1..diceCount).toSet()
    val raw = game.optJSONArray("rerollablePositions") ?: return emptySet()
    return buildSet {
        for (index in 0 until raw.length()) {
            val position = raw.optInt(index, 0)
            if (position in 1..diceCount) add(position)
        }
    }
}

/** Уже собранная приоритетная комбинация, самая длинная. */
private fun bestHeldCombo(dice: IntArray, priorities: Set<String>): FaceCombo? {
    return priorities.mapNotNull { parseFaceCombo(it) }
        .filter { rerollsToCombo(dice, it) == 0 }
        .maxByOrNull { it.count }
}

/**
 * Сколько попыток осталось — только game.rerollsRemaining (растёт вместе с maxRerolls по уровню).
 * Среди достижимых целей сначала самая длинная: 556 при целях 55 и 555 добирается до 555,
 * пока оставшихся попыток хватает. Пару забираем, когда тройку уже не собрать.
 * При равных тройках (156 и цели 555/666) оставляем обе кости и бросаем лишнюю.
 */
private fun chooseReroll(
    dice: IntArray,
    priorities: Set<String>,
    rerollsLeft: Int,
    allowed: Set<Int>,
): RerollChoice {
    if (rerollsLeft <= 0 || dice.isEmpty() || allowed.isEmpty()) return RerollChoice.Take
    val options = priorities.mapNotNull { parseFaceCombo(it) }
        .map { it to rerollsToCombo(dice, it) }
        .filter { (_, need) -> need <= rerollsLeft }
    if (options.isEmpty()) return RerollChoice.Take
    val bestCount = options.maxOf { it.first.count }
    val longest = options.filter { it.first.count == bestCount }
    val bestNeed = longest.minOf { it.second }
    if (bestNeed == 0) return RerollChoice.Take
    val facesToKeep = longest.filter { it.second == bestNeed }.map { it.first.face }.toSet()
    val outside = allowed.filter { position ->
        val face = dice.getOrNull(position - 1) ?: return@filter false
        face !in facesToKeep
    }
    val position = outside.firstOrNull()
        ?: allowed.firstOrNull { it in 1..dice.size }
        ?: return RerollChoice.Take
    return RerollChoice.Throw(position)
}