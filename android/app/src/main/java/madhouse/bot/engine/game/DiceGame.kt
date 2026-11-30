package madhouse.bot.engine.game

import madhouse.bot.data.DiceSettings
import org.json.JSONArray
import org.json.JSONObject

fun runDice(api: GameApi, settings: DiceSettings, stopped: () -> Boolean) {
    if (!settings.enabled) return
    if (!settings.freePlay && !settings.paidPlay) return
    logDice("Кости: проверяю доступные игры")
    var hub = fetchDice(api)
    val priorities = settings.priorityCombos
    val knownCombos = rewardCombos(hub)
    if (settings.freePlay) {
        while (freeAvailable(hub)) {
            if (stopped()) throw Stopped()
            hub = playDiceRound(api, priorities, knownCombos, stopped) ?: break
        }
    }
    if (settings.paidPlay && settings.paidCount > 0) {
        var left = settings.paidCount
        while (left > 0) {
            if (stopped()) throw Stopped()
            hub = fetchDice(api)
            val free = freeAvailable(hub)
            if (!settings.freePlay && free) {
                playDiceRound(api, priorities, knownCombos, stopped)
                continue
            }
            val cost = hub.optJSONObject("nextStartCost")
            val currency = cost?.optString("currency")
            val amount = cost?.optInt("amount", 0) ?: 0
            if (currency != "dollar" || amount <= 0) {
                logDice("Кости: платный старт недоступен")
                break
            }
            if (playDiceRound(api, priorities, knownCombos, stopped) == null) break
            left -= 1
        }
    }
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

private fun playDiceRound(
    api: GameApi,
    priorities: Set<String>,
    knownCombos: Set<String>,
    stopped: () -> Boolean,
): JSONObject? {
    val started = try {
        api.obj("POST", "/api/dice-game/start", JSONObject().put("operationId", op("dice-start")))
    } catch (error: ApiError) {
        logDice("Кости: не начал — $error")
        return null
    }
    if (started.opt("success") == false) {
        logDice("Кости: ${started.optString("error")}")
        return null
    }
    var game = started.optJSONObject("game") ?: return fetchDice(api)
    val gameId = game.optString("gameId")
    if (gameId.isBlank()) return fetchDice(api)
    var dice = diceValues(game)
    logDice("Кости: выпало ${dice.joinToString("-")}")
    val interested = priorities.intersect(knownCombos)
    while ((game.optInt("rerollsRemaining", 0) > 0) && interested.isNotEmpty()) {
        if (matchesPriority(dice, interested)) break
        val position = pickReroll(dice, interested) ?: break
        val rerolled = try {
            api.obj(
                "POST",
                "/api/dice-game/$gameId/reroll",
                JSONObject().put("position", position).put("operationId", op("dice-reroll")),
            )
        } catch (error: ApiError) {
            logDice("Кости: переброс — $error")
            break
        }
        if (rerolled.opt("success") == false) break
        game = rerolled.optJSONObject("game") ?: game
        dice = diceValues(game)
        logDice("Кости: переброс #$position → ${dice.joinToString("-")}")
        if (stopped()) throw Stopped()
    }
    val collected = try {
        api.obj(
            "POST",
            "/api/dice-game/$gameId/collect",
            JSONObject().put("operationId", op("dice-collect")),
        )
    } catch (error: ApiError) {
        logDice("Кости: не забрал — $error")
        return fetchDice(api)
    }
    val reward = collected.optJSONObject("game")?.optJSONObject("reward")
    val combo = reward?.optString("combination")
    val bucks = reward?.optInt("dollar", 0) ?: 0
    val detail = when {
        !combo.isNullOrBlank() -> "комбинация $combo"
        bucks > 0 -> "баксы +$bucks"
        else -> "без комбинации"
    }
    logDice("Кости: итог — $detail")
    sleepMs(500, stopped)
    return fetchDice(api)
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