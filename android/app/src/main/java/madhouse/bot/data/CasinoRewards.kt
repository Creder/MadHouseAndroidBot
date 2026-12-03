package madhouse.bot.data

import org.json.JSONArray
import org.json.JSONObject

data class CasinoPiece(
    val label: String,
    val unlocked: Int,
    val total: Int,
) {
    val done: Boolean get() = total > 0 && unlocked >= total
}

data class CasinoCombo(
    val id: String,
    val title: String,
    val reward: String,
    val pieces: List<CasinoPiece>,
)

fun pokerComboTitle(id: String): String = when (id) {
    "high_card" -> "Старшая карта"
    "pair" -> "Пара"
    "two_pair" -> "Две пары"
    "three_of_a_kind" -> "Тройка"
    "straight" -> "Стрит"
    "flush" -> "Флеш"
    "full_house" -> "Фулл-хаус"
    "four_of_a_kind" -> "Каре"
    "straight_flush" -> "Стрит-флеш"
    "royal_flush" -> "Роял-флеш"
    else -> id
}

fun parseDiceCombos(hub: JSONObject): List<CasinoCombo> =
    parseCombos(hub.optJSONArray("rewards"), dice = true)

fun parsePokerCombos(hub: JSONObject): List<CasinoCombo> =
    parseCombos(hub.optJSONArray("rewards"), dice = false)

private fun parseCombos(rows: JSONArray?, dice: Boolean): List<CasinoCombo> {
    if (rows == null) return emptyList()
    val out = mutableListOf<CasinoCombo>()
    for (index in 0 until rows.length()) {
        val row = rows.optJSONObject(index) ?: continue
        val id = row.optString("combination").trim()
        if (id.isEmpty()) continue
        out.add(
            CasinoCombo(
                id = id,
                title = if (dice) id else pokerComboTitle(id),
                reward = rewardText(row),
                pieces = piecesOf(row.optJSONArray("entityRewards")),
            ),
        )
    }
    return out
}

private fun rewardText(row: JSONObject): String {
    val parts = mutableListOf<String>()
    val exp = row.optInt("exp", 0)
    val gold = row.optInt("gold", 0)
    val dollar = row.optInt("dollar", 0)
    val pills = row.optInt("pills", 0)
    if (exp > 0) parts.add("$exp опыта")
    if (gold > 0) parts.add("$gold монет")
    if (dollar > 0) parts.add("$dollar баксов")
    if (pills > 0) parts.add("$pills пилюль")
    val weighted = row.optJSONArray("weightedRewards")
    if (weighted != null) {
        for (index in 0 until weighted.length()) {
            val item = weighted.optJSONObject(index) ?: continue
            val type = item.optString("type")
            if (type.isBlank()) continue
            val amount = item.optInt("amount", 1).coerceAtLeast(1)
            val name = weightedLabel(type)
            parts.add(if (amount > 1) "$name ×$amount" else name)
        }
    }
    return parts.joinToString(" · ").ifBlank { "без награды" }
}

private fun piecesOf(rows: JSONArray?): List<CasinoPiece> {
    if (rows == null) return emptyList()
    val groups = linkedMapOf<String, IntArray>()
    for (index in 0 until rows.length()) {
        val item = rows.optJSONObject(index) ?: continue
        val type = item.optString("type")
        if (type !in uniqueTypes) continue
        val name = item.optString("name").ifBlank { "#${item.optInt("entityId")}" }
        val label = "${entityKind(type)} $name"
        val slot = groups.getOrPut(label) { intArrayOf(0, 0) }
        slot[1] += 1
        val state = item.optJSONObject("playerState")
        if (state?.optBoolean("unlocked") == true || state?.optBoolean("owned") == true) slot[0] += 1
    }
    return groups.map { (label, slot) -> CasinoPiece(label, slot[0], slot[1]) }
}

private val uniqueTypes = setOf("clothing_item", "weapon", "pet", "ornament", "room")

private fun entityKind(type: String): String = when (type) {
    "clothing_item" -> "одежда"
    "weapon" -> "оружие"
    "pet" -> "питомец"
    "ornament" -> "тату"
    "room" -> "комната"
    else -> type
}

private fun weightedLabel(type: String): String = when (type) {
    "energy_booster_small" -> "малый энергетик"
    "energy_booster" -> "энергетик"
    "combat_heal_10" -> "аптечка"
    "combat_heal_full" -> "полная аптечка"
    else -> type.replace('_', ' ')
}
