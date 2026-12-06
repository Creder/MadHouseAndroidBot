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
                playerId = longOf(person, node, "playerId"),
                rank = intOf(person, node, "rank"),
            ),
        )
    }
}

fun JSONObject.optBattleRoster(): JSONArray? =
    optJSONArray("participants")
        ?: optJSONArray("players")
        ?: optJSONObject("battle")?.optJSONArray("participants")
        ?: optJSONObject("room")?.optJSONArray("participants")

fun JSONObject.optBattleLeaderboard(): JSONArray? = optJSONArray("leaderboard")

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
    val selfId = playerId?.toLong()
    return roster.map { person ->
        val isSelf = (selfId != null && person.playerId == selfId) ||
            (nick.isNotEmpty() && person.name.equals(nick, ignoreCase = true))
        if (!isSelf) person
        else person.copy(
            health = health ?: person.health,
            damageDealt = damage ?: person.damageDealt,
            playerId = person.playerId ?: selfId,
        )
    }
}

fun applyLeaderboardDamage(
    roster: List<BattleParticipant>,
    board: JSONArray?,
    leaderPlayerId: Long?,
): List<BattleParticipant> {
    if (board == null || board.length() == 0) {
        return if (leaderPlayerId == null) roster
        else roster.map { person ->
            person.copy(leader = person.playerId != null && person.playerId == leaderPlayerId)
        }
    }
    val byId = LinkedHashMap<Long, Pair<Int, Int>>()
    for (i in 0 until board.length()) {
        val row = board.optJSONObject(i) ?: continue
        val id = row.jsonLong("playerId") ?: continue
        val dmg = row.jsonInt("damageDealt") ?: continue
        val rank = row.jsonInt("rank") ?: (i + 1)
        byId[id] = dmg to rank
    }
    if (byId.isEmpty()) return roster
    val seen = mutableSetOf<Long>()
    val updated = roster.map { person ->
        val id = person.playerId
        val stat = id?.let { byId[it] }
        if (id != null && stat != null) {
            seen.add(id)
            person.copy(
                damageDealt = stat.first,
                rank = stat.second,
                leader = leaderPlayerId != null && id == leaderPlayerId,
            )
        } else if (leaderPlayerId != null) {
            person.copy(leader = person.playerId == leaderPlayerId)
        } else {
            person
        }
    }
    val extra = byId.entries
        .filter { it.key !in seen }
        .map { (id, stat) ->
            BattleParticipant(
                name = "#$id",
                health = null,
                maxHealth = null,
                damageDealt = stat.first,
                leader = leaderPlayerId != null && id == leaderPlayerId,
                playerId = id,
                rank = stat.second,
            )
        }
    return (updated + extra).sortedWith(
        compareBy<BattleParticipant> { it.rank ?: Int.MAX_VALUE }
            .thenByDescending { it.damageDealt ?: -1 }
            .thenBy { it.name.lowercase() },
    )
}

private fun mergeParticipant(old: BattleParticipant, incoming: BattleParticipant): BattleParticipant =
    old.copy(
        name = incoming.name.ifBlank { old.name },
        health = incoming.health ?: old.health,
        maxHealth = incoming.maxHealth ?: old.maxHealth,
        damageDealt = incoming.damageDealt ?: old.damageDealt,
        leader = incoming.leader || old.leader,
        playerId = incoming.playerId ?: old.playerId,
        rank = incoming.rank ?: old.rank,
    )

private fun personKey(person: BattleParticipant): String =
    person.playerId?.let { "id:$it" } ?: person.name.trim().lowercase()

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

private fun longOf(primary: JSONObject, fallback: JSONObject, vararg keys: String): Long? {
    for (key in keys) {
        primary.jsonLong(key)?.let { return it }
        if (fallback !== primary) fallback.jsonLong(key)?.let { return it }
    }
    return null
}

private fun flag(node: JSONObject, vararg keys: String): Boolean =
    keys.any { key -> node.optBoolean(key) }

private fun JSONObject.jsonInt(key: String): Int? {
    val value = jsonLong(key) ?: return null
    if (value > Int.MAX_VALUE || value < Int.MIN_VALUE) return null
    return value.toInt()
}

private fun JSONObject.jsonLong(key: String): Long? {
    if (!has(key) || isNull(key)) return null
    return when (val raw = opt(key)) {
        is Int -> raw.toLong()
        is Long -> raw
        is Double -> raw.toLong()
        is String -> raw.toLongOrNull()
        else -> null
    }
}
