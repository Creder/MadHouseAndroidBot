package madhouse.bot.event.ny2027

import madhouse.bot.event.EventSnapshot
import org.json.JSONObject

internal fun EventSnapshot.withGiftState(gift: JSONObject): EventSnapshot {
    if (gift.opt("success") == false) return this
    val balances = gift.optJSONObject("balances")
    val costs = gift.optJSONObject("costs")
    return copy(
        giftLoaded = true,
        giftStatus = gift.optString("status"),
        flakes = balances?.optInt("flakes", flakes) ?: flakes,
        eventDollar = balances?.optInt("dollar", eventDollar) ?: eventDollar,
        giftFree = balances?.optInt("free", giftFree) ?: giftFree,
        giftCostFlakes = costs?.optInt("flakes", giftCostFlakes) ?: giftCostFlakes,
        giftCostDollar = costs?.optInt("dollar", giftCostDollar) ?: giftCostDollar,
        giftCostFree = costs?.optInt("free", giftCostFree) ?: giftCostFree,
        giftWon = parseNy2027GiftWon(gift.optJSONObject("won")),
    )
}

val ny2027GiftWonLabels: List<Pair<String, String>> = listOf(
    "gold" to "Золото",
    "pills" to "Пилюли",
    "flakes" to "Снежинки",
    "dollar" to "Купюры",
    "pokerChips" to "Фишки",
    "bloodBottles" to "Кровь",
    "mask" to "Маска (клад)",
    "belt" to "Ремень (клад)",
    "bones" to "Кости (клад)",
    "cards" to "Карты (клад)",
    "sack" to "Оружие",
)

fun ny2027GiftPrizeLine(prize: JSONObject?): String {
    if (prize == null) return "пусто"
    val type = prize.optString("type")
    val amount = prize.optInt("amount", 1)
    val label = ny2027GiftWonLabels.firstOrNull { it.first == type }?.second ?: type
    return when (type) {
        "sack" -> label
        else -> if (amount > 1) "$label ×$amount" else label
    }
}

private fun parseNy2027GiftWon(won: JSONObject?): Map<String, Int> {
    if (won == null) return emptyMap()
    val out = linkedMapOf<String, Int>()
    won.keys().forEach { key ->
        out[key] = won.optInt(key, 0)
    }
    return out
}