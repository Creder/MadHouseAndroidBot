package madhouse.bot.engine.domain

import madhouse.bot.engine.network.ApiError
import madhouse.bot.engine.network.GameApi
import madhouse.bot.engine.network.Stopped
import madhouse.bot.engine.network.n
import madhouse.bot.engine.network.obj
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder

fun befriendAfterFight(
    api: GameApi,
    battleId: String,
    playerId: Int,
    delayMin: Long,
    delayMax: Long,
    stopped: () -> Boolean,
) {
    try {
        setEngineActivity("Заявки в друзья")
        val battle = api.obj("GET", "/api/bosses/battles/$battleId")
        if (battle.optString("status") == "active") return
        val others = battlePeople(battle).filter { it.first != playerId }
        if (others.isEmpty()) {
            logFriend("В бою кроме тебя никого не было")
            return
        }
        val friends = pageIds(api, "/api/friends", 100, delayMin, delayMax, stopped)
        val outgoing = try {
            pageIds(api, "/api/friends/requests/outgoing", 50, delayMin, delayMax, stopped)
        } catch (error: ApiError) {
            logFriend("не прочитал исходящие заявки: $error")
            emptySet()
        }
        val known = friends + outgoing
        val targets = others.filter { it.first !in known }
        logFriend(
            "Участников ${others.size}, друзей ${friends.size}, исходящих заявок ${outgoing.size}, новых ${targets.size}",
        )
        if (targets.isEmpty()) {
            logFriend("Заявки не нужны: все участники уже в друзьях или заявка уже отправлена")
            return
        }
        for ((pid, name) in targets) {
            if (stopped()) throw Stopped()
            extraDelay(delayMin, delayMax, stopped)
            val sent = sendRequest(api, pid, name, stopped) ?: continue
            when {
                sent.opt("success") == false -> logFriend(
                    "не отправил заявку $name #$pid: ${
                        sent.optString(
                            "error"
                        )
                    }"
                )

                sent.optBoolean("isDuplicate") -> logFriend("заявка уже была: $name #$pid")
                else -> logFriend("Заявка в друзья: $name #$pid")
            }
        }
    } catch (error: Stopped) {
        throw error
    } catch (error: Exception) {
        logFriend("заявки в друзья не отправил: ${error.message ?: error.javaClass.simpleName}")
    }
}

private fun battlePeople(battle: JSONObject): List<Pair<Int, String>> {
    val people = battle.optJSONArray("participants") ?: return emptyList()
    val found = mutableListOf<Pair<Int, String>>()
    val seen = mutableSetOf<Int>()
    for (index in 0 until people.length()) {
        val part = people.optJSONObject(index) ?: continue
        val id = part.n("playerId") ?: continue
        if (!seen.add(id)) continue
        val name = part.optString("nickname").ifBlank { part.optString("username") }
            .ifBlank { id.toString() }
        found.add(id to name)
    }
    return found
}

private fun pageIds(
    api: GameApi,
    path: String,
    limit: Int,
    delayMin: Long,
    delayMax: Long,
    stopped: () -> Boolean,
): Set<Int> {
    val found = mutableSetOf<Int>()
    var cursor: String? = null
    val seen = mutableSetOf<String>()
    repeat(500) {
        if (stopped()) throw Stopped()
        val query = buildString {
            append("limit=$limit")
            if (!cursor.isNullOrBlank()) {
                append("&cursor=")
                append(URLEncoder.encode(cursor, Charsets.UTF_8.name()))
            }
        }
        val page = api.obj("GET", path, query = query)
        val items = page.optJSONArray("items") ?: JSONArray()
        for (index in 0 until items.length()) {
            val item = items.optJSONObject(index) ?: continue
            val id = item.obj("player")?.n("playerId") ?: item.n("playerId")
            if (id != null) found.add(id)
        }
        val next = page.opt("nextCursor")
        if (next !is String || next.isBlank() || !seen.add(next)) return found
        cursor = next
        extraDelay(delayMin, delayMax, stopped)
    }
    return found
}

private fun sendRequest(
    api: GameApi,
    playerId: Int,
    name: String,
    stopped: () -> Boolean
): JSONObject? {
    repeat(4) { attempt ->
        try {
            return api.obj("POST", "/api/friends/requests", JSONObject().put("playerId", playerId))
        } catch (error: ApiError) {
            if (error.status == 429 && attempt < 3) {
                val retry =
                    (error.payload as? JSONObject)?.optDouble("retryAfterSeconds", 2.0) ?: 2.0
                val wait = (retry * 1000).toLong().coerceAtLeast(1000)
                logFriend("лимит заявок, жду ${wait / 1000} с и повторяю $name")
                sleepMs(wait, stopped)
            } else {
                logFriend("не отправил заявку $name #$playerId: $error")
                return null
            }
        }
    }
    return null
}
