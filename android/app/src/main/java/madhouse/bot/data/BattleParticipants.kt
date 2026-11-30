package madhouse.bot.data

import org.json.JSONArray

fun JSONArray.toBattleParticipants(): List<BattleParticipant> = buildList {
    for (i in 0 until length()) {
        val person = optJSONObject(i) ?: continue
        val nick = person.optString("nickname").ifBlank { person.optString("username") }
        if (nick.isBlank()) continue
        add(
            BattleParticipant(
                name = nick,
                health = person.jsonInt("health"),
                maxHealth = person.jsonInt("maxHealth"),
                damageDealt = person.jsonInt("damageDealt"),
                leader = person.optString("role") == "leader",
            ),
        )
    }
}

private fun org.json.JSONObject.jsonInt(key: String): Int? {
    if (!has(key) || isNull(key)) return null
    return when (val raw = opt(key)) {
        is Int -> raw
        is Long -> raw.toInt()
        is Double -> raw.toInt()
        is String -> raw.toIntOrNull()
        else -> null
    }
}