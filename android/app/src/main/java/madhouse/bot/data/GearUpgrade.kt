package madhouse.bot.data

import org.json.JSONArray
import org.json.JSONObject

val upgradeCurrencyChoices = listOf(
    "gold" to "Золото",
    "dollar" to "Доллары",
    "pills" to "Пилюли",
)

fun normalizeUpgradeCurrency(raw: String?): String = when (raw?.trim()?.lowercase()) {
    "dollar", "pills" -> raw.trim().lowercase()
    else -> "gold"
}

fun upgradeCurrencyShort(code: String): String = when (normalizeUpgradeCurrency(code)) {
    "dollar" -> "долл."
    "pills" -> "пил."
    else -> "зол."
}

fun readUpgradeCosts(row: JSONObject): Map<String, Int> {
    val costs = row.optJSONObject("costs")
    if (costs != null) {
        val parsed = linkedMapOf<String, Int>()
        for (key in costs.keys()) {
            val amount = costs.optInt(key, -1)
            if (amount >= 0) parsed[key] = amount
        }
        if (parsed.isNotEmpty()) return parsed
    }
    if (row.has("cost") && !row.isNull("cost")) {
        val legacy = row.optInt("cost", -1)
        if (legacy >= 0) return mapOf("gold" to legacy)
    }
    return emptyMap()
}

fun upgradeCost(row: JSONObject, currency: String): Int? {
    val key = normalizeUpgradeCurrency(currency)
    return readUpgradeCosts(row)[key]
}

fun costsFromOptions(options: JSONArray?): JSONObject {
    val costs = JSONObject()
    if (options == null) return costs
    for (index in 0 until options.length()) {
        val option = options.optJSONObject(index) ?: continue
        val currency = option.optString("currency").trim()
        if (currency.isEmpty()) continue
        val amount = option.optInt("currentCost", -1)
        if (amount >= 0) costs.put(currency, amount)
    }
    return costs
}