package madhouse.bot.engine.domain

import madhouse.bot.data.BloodSetStat
import madhouse.bot.data.CatalystUse
import madhouse.bot.data.GameStats
import madhouse.bot.engine.network.GameApi
import org.json.JSONArray
import org.json.JSONObject

fun loadGameStats(api: GameApi): GameStats {
    var purchased = 0
    var owned = 0
    for (category in 2..8) {
        val payload = api.obj("GET", "/api/clothing/by-category/$category")
        val items = payload.optJSONArray("items") ?: continue
        for (index in 0 until items.length()) {
            val item = items.optJSONObject(index) ?: continue
            if (!item.optBoolean("owned")) continue
            owned++
            if (clothingUnlockType(item) == "purchase") purchased++
        }
    }
    val installed = api.obj("GET", "/api/clothing/items/mutagens/installed")
    val catalystRows = installedItems(installed)
    val grouped = linkedMapOf<String, Int>()
    for (index in 0 until catalystRows.length()) {
        val row = catalystRows.optJSONObject(index) ?: continue
        val label = catalystLabel(row)
        grouped[label] = (grouped[label] ?: 0) + 1
    }
    val trader = api.obj("GET", "/api/trader/state")
    val exchange = trader.optJSONObject("exchange") ?: JSONObject()
    val sets = mutableListOf<BloodSetStat>()
    var piecesOwned = 0
    var piecesTotal = 0
    val setRows = exchange.optJSONArray("sets")
    if (setRows != null) {
        for (index in 0 until setRows.length()) {
            val set = setRows.optJSONObject(index) ?: continue
            val items = set.optJSONArray("items")
            var setOwned = set.optInt("ownedCount", 0).coerceAtLeast(0)
            var setTotal = set.optInt("totalCount", 0).coerceAtLeast(0)
            if (items != null && setTotal <= 0) {
                setTotal = items.length()
                setOwned = 0
                for (itemIndex in 0 until items.length()) {
                    if (items.optJSONObject(itemIndex)?.optBoolean("isOwned") == true) setOwned++
                }
            }
            piecesOwned += setOwned
            piecesTotal += setTotal
            sets += BloodSetStat(
                name = set.optString("name").ifBlank { "Сет ${set.optInt("setId")}" },
                owned = setOwned,
                total = setTotal,
            )
        }
    }
    val remaining = exchange.optInt("remainingRewards", (piecesTotal - piecesOwned).coerceAtLeast(0)).coerceAtLeast(0)
    return GameStats(
        loaded = true,
        purchasedClothing = purchased,
        ownedClothing = owned,
        catalysts = grouped.map { CatalystUse(it.key, it.value) },
        enhancedClothing = catalystRows.length(),
        bottlesOpened = openedBottles(trader, exchange),
        bottlesHeld = trader.optInt("bloodBottles", 0).coerceAtLeast(0),
        piecesOwned = piecesOwned,
        piecesLeft = remaining,
        dropChance = dropChanceText(trader, exchange),
        sets = sets,
    )
}

private fun clothingUnlockType(item: JSONObject): String {
    val unlock = item.optJSONObject("unlock")
    val raw = unlock?.optString("conditionType").orEmpty()
        .ifBlank { item.optJSONObject("unlockCondition")?.optString("conditionType").orEmpty() }
        .ifBlank { item.optString("conditionType") }
        .trim()
        .lowercase()
    return raw.ifBlank { "purchase" }
}

private fun installedItems(payload: JSONObject): JSONArray {
    payload.optJSONArray("items")?.let { return it }
    payload.optJSONArray("installed")?.let { return it }
    payload.optJSONArray("installedMutagens")?.let { return it }
    payload.optJSONArray("mutagens")?.let { return it }
    return JSONArray()
}

private fun catalystLabel(row: JSONObject): String {
    val name = row.optString("name").trim()
    if (name.isNotBlank()) return name
    val type = row.optString("mutagenType").ifBlank { row.optString("type") }.trim().uppercase()
    val level = row.optInt("mutagenLevel", row.optInt("level", 0))
    return when {
        type.isNotBlank() && level > 0 -> "Катализатор $type-$level"
        type.isNotBlank() -> "Катализатор $type"
        else -> "Катализатор"
    }
}

private fun openedBottles(trader: JSONObject, exchange: JSONObject): Int? {
    val keys = listOf(
        "openedBottles", "bottlesOpened", "opened", "exchanged", "exchanges", "openedCount", "exchangeCount",
    )
    for (key in keys) {
        if (exchange.has(key) && !exchange.isNull(key)) return exchange.optInt(key, 0).coerceAtLeast(0)
        if (trader.has(key) && !trader.isNull(key)) return trader.optInt(key, 0).coerceAtLeast(0)
    }
    return null
}

private fun dropChanceText(trader: JSONObject, exchange: JSONObject): String {
    val keys = listOf("dropChance", "winChance", "clothingChance", "chance", "successChance")
    for (key in keys) {
        chanceValue(exchange, key)?.let { return it }
        chanceValue(trader, key)?.let { return it }
    }
    return ""
}

private fun chanceValue(node: JSONObject, key: String): String? {
    if (!node.has(key) || node.isNull(key)) return null
    val raw = node.optDouble(key, Double.NaN)
    if (raw.isNaN()) return null
    val percent = if (raw <= 1.0) raw * 100.0 else raw
    val rounded = kotlin.math.round(percent * 10.0) / 10.0
    return if (rounded % 1.0 == 0.0) "${rounded.toInt()}%" else "$rounded%"
}
