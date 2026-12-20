package madhouse.bot.engine.network

import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import org.json.JSONTokener
import java.util.UUID
import java.util.concurrent.TimeUnit

const val GAME_BASE = "https://cargohustle.online"
const val BROWSER_UA =
    "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
            "(KHTML, like Gecko) Chrome/154.0.0.0 Safari/537.36"

private val ALLOWED = listOf(
    "/api/bosses", "/api/me", "/api/clothing", "/api/floors",
    "/api/weapons", "/api/pets", "/api/friends", "/api/works", "/api/clans",
    "/api/players", "/api/leaderboard", "/api/mutagens", "/api/stash",
    "/api/character-stats", "/api/dice-game", "/api/poker-game", "/api/combat",
    "/api/clan-hub", "/api/ornaments", "/api/trader",
)

class ApiError(val status: Int, val payload: Any?) :
    RuntimeException("HTTP $status: ${payloadMessage(payload)}")

class Stopped : RuntimeException()

private fun payloadMessage(payload: Any?): String = when (payload) {
    is JSONObject -> payload.optString("error").ifBlank { payload.toString() }
    else -> payload?.toString().orEmpty()
}

class GameApi(
    var token: String,
    private val renew: () -> String,
    private val stopped: () -> Boolean,
) {
    private val http = OkHttpClient.Builder()
        .callTimeout(30, TimeUnit.SECONDS)
        .build()
    private val json = "application/json".toMediaType()

    fun request(method: String, path: String, body: JSONObject? = null, query: String = ""): Any {
        if (ALLOWED.none { path.startsWith(it) }) {
            throw RuntimeException("API не в белом списке бота: $path")
        }
        ensureToken(false)
        return send(method, path, body, query, retryAuth = true)
    }

    private fun send(
        method: String,
        path: String,
        body: JSONObject?,
        query: String,
        retryAuth: Boolean
    ): Any {
        if (stopped()) throw Stopped()
        val url = GAME_BASE + path + if (query.isBlank()) "" else "?$query"
        val builder = Request.Builder()
            .url(url)
            .header("Authorization", "Bearer $token")
            .header("Accept", "application/json")
            .header("Content-Type", "application/json")
            .header("User-Agent", BROWSER_UA)
        val req = if (body == null && method == "GET") {
            builder.get().build()
        } else {
            builder.method(method, (body?.toString() ?: "{}").toRequestBody(json)).build()
        }
        http.newCall(req).execute().use { response ->
            val raw = response.body?.string().orEmpty()
            val payload: Any? = if (raw.isBlank()) JSONObject() else JSONTokener(raw).nextValue()
            if (response.code == 401 && retryAuth) {
                ensureToken(true)
                return send(method, path, body, query, retryAuth = false)
            }
            if (!response.isSuccessful) throw ApiError(response.code, payload)
            return payload ?: JSONObject()
        }
    }

    fun ensureToken(force: Boolean) {
        if (!force && tokenFresh(token)) return
        token = renew()
        if (token.isBlank()) throw RuntimeException("нет ключа игры")
    }

    fun obj(
        method: String,
        path: String,
        body: JSONObject? = null,
        query: String = ""
    ): JSONObject {
        val payload = request(method, path, body, query)
        return payload as? JSONObject ?: JSONObject()
    }
}

fun op(prefix: String = ""): String {
    val id = UUID.randomUUID().toString()
    return if (prefix.isBlank()) id else "$prefix-$id"
}

fun JSONObject.n(key: String): Int? {
    if (!has(key) || isNull(key)) return null
    return when (val value = opt(key)) {
        is Int -> value
        is Long -> value.toInt()
        is Double -> if (value % 1.0 == 0.0) value.toInt() else null
        is String -> value.toIntOrNull()
        else -> null
    }
}

fun JSONObject.obj(key: String): JSONObject? = optJSONObject(key)

fun tokenFresh(token: String): Boolean {
    if (token.isBlank() || token.startsWith("paste ")) return false
    val parts = token.split('.')
    if (parts.size < 2) return false
    val payload = parts[1]
    val padded = payload + "=".repeat((4 - payload.length % 4) % 4)
    val json = try {
        JSONObject(
            String(
                android.util.Base64.decode(
                    padded,
                    android.util.Base64.URL_SAFE or android.util.Base64.NO_WRAP
                )
            )
        )
    } catch (_: Exception) {
        return false
    }
    val exp = json.optLong("exp", 0L)
    return exp > 0L && exp * 1000L - System.currentTimeMillis() > 5 * 60 * 1000L
}
