package madhouse.bot.engine.domain

import madhouse.bot.data.JsonFiles
import madhouse.bot.data.PokerSettings
import madhouse.bot.engine.EngineRuntime
import madhouse.bot.engine.network.ApiError
import madhouse.bot.engine.network.GameApi
import madhouse.bot.engine.network.Stopped
import madhouse.bot.engine.network.op
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import kotlin.math.min

/** Покер вне боёв: фишка за баксы, затем игры по счётчику. */
fun ensurePoker(
    api: GameApi,
    settings: PokerSettings,
    configFile: File,
    delayMin: Long,
    delayMax: Long,
    stopped: () -> Boolean,
    paidGate: PaidAttemptGate,
) {
    if (!settings.enabled) return
    val left = readPokerPaidCount(configFile)
    if (!paidGate.allows(left)) return
    runPoker(api, settings, configFile, delayMin, delayMax, stopped)
    paidGate.note(left, readPokerPaidCount(configFile))
}

private fun runPoker(
    api: GameApi,
    settings: PokerSettings,
    configFile: File,
    delayMin: Long,
    delayMax: Long,
    stopped: () -> Boolean,
) {
    setEngineActivity("Казино · покер")
    logPoker("Покер: проверяю стол")
    var hub = fetchPoker(api)
    val strengths = comboStrengths(hub)
    resumePoker(api, hub, settings.priorityCombos, strengths, delayMin, delayMax, stopped)?.let {
        hub = it
    }
    while (readPokerPaidCount(configFile) > 0) {
        if (stopped()) throw Stopped()
        hub = fetchPoker(api)
        resumePoker(api, hub, settings.priorityCombos, strengths, delayMin, delayMax, stopped)?.let {
            hub = it
        }
        if (activePoker(hub) != null) {
            logPoker("Покер: активная игра не закрылась")
            break
        }
        if (hub.optInt("chipBalance", 0) <= 0) {
            if (!buyPokerChip(api, hub, stopped)) break
        }
        pokerPause(delayMin, delayMax, stopped)
        val round = playPokerRound(api, settings.priorityCombos, strengths, delayMin, delayMax, stopped)
            ?: break
        if (!round) break
        val left = decrementPokerPaidCount(configFile)
        logPoker("Покер: игра сыграна, в настройках осталось $left")
        pokerPause(delayMin, delayMax, stopped)
    }
}

private fun fetchPoker(api: GameApi): JSONObject {
    val hub = api.obj("GET", "/api/poker-game")
    EngineRuntime.casino.publishPoker(hub)
    return hub
}

private fun buyPokerChip(api: GameApi, hub: JSONObject, stopped: () -> Boolean): Boolean {
    val price = hub.optJSONObject("chipPurchase")?.optInt("unitPriceDollar", 0) ?: 0
    val dollars = hub.optJSONObject("wallet")?.optInt("dollar", 0) ?: 0
    if (price <= 0) {
        logPoker("Покер: сервер не прислал цену фишки")
        return false
    }
    if (dollars < price) {
        logPoker("Покер: фишка стоит $price баксов, на балансе $dollars")
        return false
    }
    val bought = try {
        api.obj(
            "POST",
            "/api/poker-game/chips/purchase",
            JSONObject().put("quantity", 1).put("operationId", op("poker-buy")),
        )
    } catch (error: ApiError) {
        logPoker("Покер: не купил фишку — $error")
        return false
    }
    if (bought.opt("success") == false) {
        logPoker("Покер: покупка фишки — ${bought.optString("error")}")
        return false
    }
    EngineRuntime.player.noteFight(bought)
    val paid = bought.optInt("totalPrice", price)
    logPoker("Покер: купил фишку за $paid баксов")
    if (stopped()) throw Stopped()
    return true
}

private fun playPokerRound(
    api: GameApi,
    priorities: Set<String>,
    strengths: Map<String, Int>,
    delayMin: Long,
    delayMax: Long,
    stopped: () -> Boolean,
): Boolean? {
    val started = try {
        api.obj("POST", "/api/poker-game/start", JSONObject().put("operationId", op("poker-start")))
    } catch (error: ApiError) {
        if (error.status == 409) {
            val hub = fetchPoker(api)
            val active = activePoker(hub) ?: gameNode(error.payload)
            if (active != null) {
                logPoker("Покер: 409 — продолжаю раздачу")
                return finishPoker(api, active, priorities, strengths, delayMin, delayMax, stopped)
            }
        }
        logPoker("Покер: не начал — $error")
        return null
    }
    EngineRuntime.player.noteFight(started)
    if (started.opt("success") == false) {
        logPoker("Покер: ${started.optString("error")}")
        return null
    }
    val game = started.optJSONObject("game") ?: return null
    return finishPoker(api, game, priorities, strengths, delayMin, delayMax, stopped)
}

private fun resumePoker(
    api: GameApi,
    hub: JSONObject,
    priorities: Set<String>,
    strengths: Map<String, Int>,
    delayMin: Long,
    delayMax: Long,
    stopped: () -> Boolean,
): JSONObject? {
    val active = activePoker(hub) ?: return null
    logPoker("Покер: есть незакрытая раздача")
    finishPoker(api, active, priorities, strengths, delayMin, delayMax, stopped)
    return fetchPoker(api)
}

private fun finishPoker(
    api: GameApi,
    game: JSONObject,
    priorities: Set<String>,
    strengths: Map<String, Int>,
    delayMin: Long,
    delayMax: Long,
    stopped: () -> Boolean,
): Boolean {
    var state = game
    val gameId = state.optString("gameId")
    if (gameId.isBlank()) {
        logPoker("Покер: нет gameId")
        return false
    }
    logPoker("Покер: карты ${cardLabel(state)}, ${comboName(state)}")
    var guard = 0
    var stopExchange = false
    while (guard++ < 12) {
        if (stopped()) throw Stopped()
        val status = state.optString("status")
        if (status == "collected" || status == "complete") return true
        if (status == "awaiting_collect") {
            return collectPoker(api, gameId, state, delayMin, delayMax, stopped)
        }
        val left = state.optInt("exchangesRemaining", 0).coerceAtLeast(0)
        val cards = readCards(state)
        val current = state.optString("currentCombination").ifBlank { state.optString("combination") }
        val position = if (left > 0 && !stopExchange) {
            chooseExchange(cards, priorities, strengths, current, left)
        } else {
            null
        }
        if (position == null) {
            pokerPause(delayMin, delayMax, stopped)
            val shown = try {
                api.obj(
                    "POST",
                    "/api/poker-game/$gameId/showdown",
                    JSONObject().put("operationId", op("poker-showdown")),
                )
            } catch (error: ApiError) {
                logPoker("Покер: вскрытие — $error")
                return false
            }
            if (shown.opt("success") == false) {
                logPoker("Покер: вскрытие — ${shown.optString("error")}")
                return false
            }
            state = shown.optJSONObject("game") ?: state
            continue
        }
        pokerPause(delayMin, delayMax, stopped)
        val exchanged = try {
            api.obj(
                "POST",
                "/api/poker-game/$gameId/exchange",
                JSONObject().put("position", position).put("operationId", op("poker-exchange")),
            )
        } catch (error: ApiError) {
            logPoker("Покер: обмен карты #$position — $error")
            stopExchange = true
            continue
        }
        if (exchanged.opt("success") == false) {
            logPoker("Покер: обмен — ${exchanged.optString("error")}")
            stopExchange = true
            continue
        }
        val next = exchanged.optJSONObject("game") ?: state
        val still = next.optInt("exchangesRemaining", left).coerceAtLeast(0)
        state = next
        logPoker("Покер: обмен #$position → ${cardLabel(state)}, ${comboName(state)}, осталось $still")
        if (still >= left) break
    }
    return false
}

private fun collectPoker(
    api: GameApi,
    gameId: String,
    state: JSONObject,
    delayMin: Long,
    delayMax: Long,
    stopped: () -> Boolean,
): Boolean {
    pokerPause(delayMin, delayMax, stopped)
    val collected = try {
        api.obj(
            "POST",
            "/api/poker-game/$gameId/collect",
            JSONObject().put("operationId", op("poker-collect")),
        )
    } catch (error: ApiError) {
        logPoker("Покер: не забрал — $error")
        return false
    }
    if (collected.opt("success") == false) {
        logPoker("Покер: collect — ${collected.optString("error")}")
        return false
    }
    EngineRuntime.player.noteFight(collected)
    val reward = collected.optJSONObject("game")?.optJSONObject("reward")
        ?: state.optJSONObject("reward")
    val combo = reward?.optString("combination").orEmpty().ifBlank { comboName(state) }
    val bucks = reward?.optInt("dollar", 0) ?: 0
    val detail = if (bucks > 0) "$combo, баксы +$bucks" else combo.ifBlank { "без комбинации" }
    logPoker("Покер: итог — $detail")
    return true
}

private fun activePoker(hub: JSONObject): JSONObject? {
    val node = hub.optJSONObject("activeGame") ?: return null
    if (node.optString("gameId").isBlank()) return null
    val status = node.optString("status")
    if (status == "collected" || status == "complete") return null
    return node
}

private fun gameNode(payload: Any?): JSONObject? {
    val root = payload as? JSONObject ?: return null
    return root.optJSONObject("game") ?: root.optJSONObject("activeGame")
}

private fun comboStrengths(hub: JSONObject): Map<String, Int> {
    val rows = hub.optJSONArray("rewards") ?: JSONArray()
    val out = linkedMapOf<String, Int>()
    for (index in 0 until rows.length()) {
        val row = rows.optJSONObject(index) ?: continue
        val id = row.optString("combination")
        if (id.isBlank()) continue
        out[id] = row.optInt("strength", index + 1)
    }
    return out
}

private data class PokerCard(val position: Int, val suit: String, val rank: Int)

private fun readCards(game: JSONObject): List<PokerCard> {
    val raw = game.optJSONArray("cards") ?: return emptyList()
    return buildList {
        for (index in 0 until raw.length()) {
            val card = raw.optJSONObject(index) ?: continue
            val rank = rankOf(card.optString("rank"))
            if (rank <= 0) continue
            add(PokerCard(card.optInt("position", index + 1), card.optString("suit"), rank))
        }
    }
}

private fun rankOf(raw: String): Int = when (raw.trim().uppercase()) {
    "A" -> 14
    "K" -> 13
    "Q" -> 12
    "J" -> 11
    "T", "10" -> 10
    else -> raw.toIntOrNull() ?: 0
}

private fun cardLabel(game: JSONObject): String =
    readCards(game).joinToString(" ") { "${it.rankFace()}${it.suit.take(1)}" }

private fun PokerCard.rankFace(): String = when (rank) {
    14 -> "A"
    13 -> "K"
    12 -> "Q"
    11 -> "J"
    else -> rank.toString()
}

private fun comboName(game: JSONObject): String {
    val id = game.optString("currentCombination").ifBlank { game.optString("combination") }
    return madhouse.bot.data.pokerComboTitle(id.ifBlank { "—" })
}

/**
 * Меняем одну карту, если выбранная комбинация сильнее текущей и на неё
 * оптимистично хватает оставшихся обменов. Иначе вскрываемся.
 */
private fun chooseExchange(
    cards: List<PokerCard>,
    priorities: Set<String>,
    strengths: Map<String, Int>,
    current: String,
    exchangesLeft: Int,
): Int? {
    if (cards.isEmpty() || exchangesLeft <= 0) return null
    val now = strengths[current] ?: 0
    val targets = priorities.mapNotNull { id -> strengths[id]?.let { id to it } }
        .filter { it.second > now }
        .sortedByDescending { it.second }
    for ((id, _) in targets) {
        val need = exchangesNeeded(cards, id)
        if (need <= 0 || need > exchangesLeft) continue
        val keep = keepPositions(cards, id)
        return cards.firstOrNull { it.position !in keep }?.position
            ?: cards.minByOrNull { it.rank }?.position
    }
    return null
}

private fun exchangesNeeded(cards: List<PokerCard>, target: String): Int {
    if (cards.isEmpty()) return 5
    val counts = cards.groupingBy { it.rank }.eachCount()
    val best = counts.values.maxOrNull() ?: 0
    val pairs = counts.values.count { it >= 2 }
    return when (target) {
        "pair" -> if (best >= 2) 0 else 1
        "two_pair" -> when {
            pairs >= 2 -> 0
            pairs == 1 -> 1
            else -> 2
        }
        "three_of_a_kind" -> (3 - best).coerceAtLeast(0)
        "full_house" -> when {
            best >= 3 && pairs >= 2 -> 0
            best >= 3 || pairs >= 2 -> 1
            pairs == 1 -> 2
            else -> 3
        }
        "four_of_a_kind" -> (4 - best).coerceAtLeast(0)
        "flush" -> 5 - (cards.groupingBy { it.suit }.eachCount().values.maxOrNull() ?: 0)
        "straight" -> straightMissing(cards.map { it.rank }, royal = false)
        "straight_flush" -> cards.groupBy { it.suit }.values.minOf { straightMissing(it.map { card -> card.rank }, false) }
        "royal_flush" -> cards.groupBy { it.suit }.values.minOf { straightMissing(it.map { card -> card.rank }, true) }
        else -> 0
    }
}

private fun straightMissing(ranks: Collection<Int>, royal: Boolean): Int {
    val values = ranks.toMutableSet()
    if (14 in values) values.add(1)
    val lows = if (royal) listOf(10) else (1..10).toList()
    var best = 5
    for (low in lows) {
        var have = 0
        for (offset in 0 until 5) if (low + offset in values) have++
        best = min(best, 5 - have)
    }
    return best
}

private fun keepPositions(cards: List<PokerCard>, target: String): Set<Int> {
    return when (target) {
        "flush" -> {
            val suit = cards.groupingBy { it.suit }.eachCount().maxByOrNull { it.value }?.key
            cards.filter { it.suit == suit }.map { it.position }.toSet()
        }
        "straight" -> straightKeep(cards, null, false)
        "straight_flush" -> {
            val suit = cards.groupBy { it.suit }.maxByOrNull { straightFit(it.value.map { card -> card.rank }, false) }?.key
            straightKeep(cards, suit, false)
        }
        "royal_flush" -> {
            val suit = cards.groupBy { it.suit }.maxByOrNull { straightFit(it.value.map { card -> card.rank }, true) }?.key
            straightKeep(cards, suit, true)
        }
        else -> {
            val groups = cards.groupBy { it.rank }.entries.sortedWith(
                compareByDescending<Map.Entry<Int, List<PokerCard>>> { it.value.size }.thenByDescending { it.key },
            )
            val take = if (target == "two_pair" || target == "full_house") 2 else 1
            val ranks = groups.take(take).map { it.key }.toSet()
            cards.filter { it.rank in ranks }.map { it.position }.toSet()
        }
    }
}

private fun straightFit(ranks: Collection<Int>, royal: Boolean): Int = 5 - straightMissing(ranks, royal)

private fun straightKeep(cards: List<PokerCard>, suit: String?, royal: Boolean): Set<Int> {
    val pool = if (suit == null) cards else cards.filter { it.suit == suit }
    val values = pool.map { it.rank }.toMutableSet()
    if (14 in values) values.add(1)
    val lows = if (royal) listOf(10) else (1..10).toList()
    var bestLow = 10
    var bestHave = -1
    for (low in lows) {
        val have = (0 until 5).count { low + it in values }
        if (have > bestHave) {
            bestHave = have
            bestLow = low
        }
    }
    val window = bestLow until bestLow + 5
    return pool.filter { card ->
        card.rank in window || (card.rank == 14 && 1 in window)
    }.map { it.position }.toSet()
}

private fun pokerPause(delayMin: Long, delayMax: Long, stopped: () -> Boolean) {
    val (min, max) = if (delayMax > 0) {
        val low = delayMin.coerceAtLeast(0)
        low to delayMax.coerceAtLeast(low)
    } else {
        1_200L to 2_000L
    }
    extraDelay(min, max, stopped)
}

private fun readPokerPaidCount(configFile: File): Int {
    if (!configFile.isFile) return 0
    return try {
        JSONObject(configFile.readText(Charsets.UTF_8))
            .optJSONObject("poker")
            ?.optInt("paid_count", 0)
            ?.coerceAtLeast(0) ?: 0
    } catch (_: Exception) {
        0
    }
}

private fun decrementPokerPaidCount(configFile: File): Int {
    val root = try {
        if (configFile.isFile) JSONObject(configFile.readText(Charsets.UTF_8)) else JSONObject()
    } catch (_: Exception) {
        JSONObject()
    }
    val poker = root.optJSONObject("poker") ?: JSONObject()
    val next = (poker.optInt("paid_count", 0) - 1).coerceAtLeast(0)
    poker.put("paid_count", next)
    root.put("poker", poker)
    JsonFiles.writeJson(configFile, root)
    return next
}
