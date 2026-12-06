package madhouse.bot.data

import org.json.JSONArray
import org.json.JSONObject

fun JSONArray.toBattleParticipants(): List<BattleParticipant> = buildList {
    for (i in 0 until length()) {
        val person = optJSONObject(i) ?: continue
        val node = person.optJSONObject("player")
            ?: person.optJSONObject("fighter")
            ?: person
        val nick = nickOf(node) ?: nickOf(person) ?: continue
        val down = flag(person, "isDown", "knockedOut", "defeated", "dead") ||
            flag(node, "isDown", "knockedOut", "defeated", "dead")
        add(
            BattleParticipant(
                name = nick,
                health = intOf(person, node, "health", "currentHealth", "hp", "healthCurrent")
                    ?: if (down) 0 else null,
                maxHealth = intOf(person, node, "maxHealth", "maxHp", "healthMax"),
                damageDealt = intOf(
                    person,
                    node,
                    "damageDealt",
                    "totalDamage",
                    "dealtDamage",
                    "myDamage",
                ),
                leader = person.optString("role") == "leader" ||
                    node.optString("role") == "leader" ||
                    person.optBoolean("leader") ||
                    node.optBoolean("leader"),
                playerId = intOf(person, node, "playerId"),
            ),
        )
    }
}

fun JSONObject.optBattleRoster(): JSONArray? =
    optJSONArray("participants")
        ?: optJSONArray("players")
        ?: optJSONObject("battle")?.optJSONArray("participants")
        ?: optJSONObject("room")?.optJSONArray("participants")

fun mergeBattleParticipants(
    previous: List<BattleParticipant>,
    incoming: List<BattleParticipant>,
): List<BattleParticipant> {
    if (incoming.isEmpty()) return previous
    val byKey = LinkedHashMap<String, BattleParticipant>()
    for (person in previous) byKey[personKey(person)] = person
    val incomingKeys = incoming.map { personKey(it) }.toSet()
    for (person in incoming) {
        val key = personKey(person)
        val old = byKey[key]
            ?: person.playerId?.let { id -> byKey.values.find { it.playerId == id } }
        val merged = if (old == null) person else mergeParticipant(old, person)
        if (old != null && personKey(old) != key) byKey.remove(personKey(old))
        byKey[key] = merged
    }
    val rosterLooksComplete = incoming.size >= previous.size && incoming.size >= 1
    if (rosterLooksComplete) {
        val keep = byKey.filterKeys { it in incomingKeys }
        byKey.clear()
        incoming.forEach { person ->
            val key = personKey(person)
            keep[key]?.let { byKey[key] = it }
        }
    }
    return byKey.values.toList()
}

fun applySelfBattleStats(
    roster: List<BattleParticipant>,
    health: Int?,
    damage: Int?,
    playerId: Int?,
    nickname: String?,
): List<BattleParticipant> {
    if (health == null && damage == null) return roster
    if (roster.isEmpty()) return roster
    val nick = nickname?.trim().orEmpty()
    return roster.map { person ->
        val isSelf = (playerId != null && person.playerId == playerId) ||
            (nick.isNotEmpty() && person.name.equals(nick, ignoreCase = true))
        if (!isSelf) person
        else person.copy(
            health = health ?: person.health,
            damageDealt = damage ?: person.damageDealt,
            playerId = person.playerId ?: playerId,
        )
    }
}

private fun mergeParticipant(old: BattleParticipant, incoming: BattleParticipant): BattleParticipant =
    old.copy(
        name = incoming.name.ifBlank { old.name },
        health = incoming.health ?: old.health,
        maxHealth = incoming.maxHealth ?: old.maxHealth,
        damageDealt = incoming.damageDealt ?: old.damageDealt,
        leader = incoming.leader || old.leader,
        playerId = incoming.playerId ?: old.playerId,
    )

private fun personKey(person: BattleParticipant): String =
    person.name.trim().lowercase()

private fun nickOf(node: JSONObject): String? {
    for (key in listOf("nickname", "username", "displayName", "playerName", "name")) {
        val value = node.optString(key).trim()
        if (value.isNotEmpty()) return value
    }
    return null
}

private fun intOf(primary: JSONObject, fallback: JSONObject, vararg keys: String): Int? {
    for (key in keys) {
        primary.jsonInt(key)?.let { return it }
        if (fallback !== primary) fallback.jsonInt(key)?.let { return it }
    }
    return null
}

private fun flag(node: JSONObject, vararg keys: String): Boolean =
    keys.any { key -> node.optBoolean(key) }

private fun JSONObject.jsonInt(key: String): Int? {
    if (!has(key) || isNull(key)) return null
    return when (val raw = opt(key)) {
        is Int -> raw
        is Long -> raw.toInt()
        is Double -> raw.toInt()
        is String -> raw.toIntOrNull()
        else -> null
    }
}
