package madhouse.bot.auth

import android.net.Uri
import madhouse.bot.engine.network.BROWSER_UA
import madhouse.bot.engine.network.GAME_BASE
import madhouse.bot.engine.network.tokenFresh
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.File
import java.net.URLDecoder
import java.util.concurrent.TimeUnit

private const val GAME_ORIGIN = GAME_BASE
private const val AUTH_URL = "$GAME_BASE/api/auth/telegram"
private const val GAME_HOST = "cargohustle.online"
private const val DEFAULT_BOT = "imadhouse_bot"

private val http = OkHttpClient.Builder()
    .callTimeout(30, TimeUnit.SECONDS)
    .build()

private val json = "application/json".toMediaType()

data class TelegramConfig(
    val apiId: Int,
    val apiHash: String,
    val phone: String?,
    val bot: String,
)

fun tokenFile(root: File): File = File(root, "token.txt")

fun readToken(file: File): String =
    if (file.isFile) file.readText(Charsets.UTF_8).trim() else ""

fun writeToken(file: File, token: String) {
    file.parentFile?.mkdirs()
    file.writeText(token.trim() + "\n", Charsets.UTF_8)
}

fun telegramConfigFile(root: File): File = File(root, "telegram.json")

fun writeTelegramJson(root: File, apiId: Int, apiHash: String, phone: String?, bot: String): File {
    val botName = bot.trim().removePrefix("@").ifBlank { DEFAULT_BOT }
    val body = JSONObject()
        .put("api_id", apiId)
        .put("api_hash", apiHash.trim())
    if (!phone.isNullOrBlank()) body.put("phone", phone.trim())
    body.put("bot", botName)
    val file = telegramConfigFile(root)
    file.parentFile?.mkdirs()
    file.writeText(body.toString(2) + "\n", Charsets.UTF_8)
    return file
}

fun parseTelegramJson(text: String): TelegramConfig? {
    val rootJson = try {
        JSONObject(text.trim())
    } catch (_: Exception) {
        return null
    }
    val apiId = rootJson.opt("api_id").let { value ->
        when (value) {
            is Int -> if (value > 0) value else null
            is Long -> if (value > 0L) value.toInt() else null
            is String -> value.trim().toIntOrNull()?.takeIf { it > 0 }
            else -> null
        }
    } ?: return null
    val apiHash = rootJson.optString("api_hash").trim().ifBlank { null } ?: return null
    val phone = rootJson.optString("phone").trim().ifBlank { null }
    val bot = rootJson.optString("bot").trim().removePrefix("@").ifBlank { DEFAULT_BOT }
    return TelegramConfig(apiId, apiHash, phone, bot)
}

fun readTelegramFields(root: File): madhouse.bot.data.TelegramFields {
    val file = telegramConfigFile(root)
    if (!file.isFile) return madhouse.bot.data.TelegramFields()
    val cfg = loadTelegramConfig(root) ?: return madhouse.bot.data.TelegramFields()
    val raw = try {
        JSONObject(file.readText(Charsets.UTF_8))
    } catch (_: Exception) {
        return madhouse.bot.data.TelegramFields()
    }
    return madhouse.bot.data.TelegramFields(
        apiId = raw.opt("api_id")?.toString().orEmpty().ifBlank { cfg.apiId.toString() },
        apiHash = raw.optString("api_hash").ifBlank { cfg.apiHash },
        phone = raw.optString("phone").ifBlank { cfg.phone.orEmpty() },
        bot = raw.optString("bot").ifBlank { cfg.bot },
    )
}

fun hasGameAuthSetup(root: File): Boolean {
    val token = readToken(tokenFile(root))
    if (token.isNotBlank() && !token.startsWith("paste ")) return true
    if (loadTelegramConfig(root) != null) return true
    val initFile = File(root, "init_data.txt")
    return initFile.isFile && initFile.readText(Charsets.UTF_8).trim().contains("hash=")
}

fun loadTelegramConfig(root: File): TelegramConfig? {
    val file = telegramConfigFile(root)
    if (!file.isFile) return null
    return parseTelegramJson(file.readText(Charsets.UTF_8))
}

/** tgWebAppData from a WebView URL returned by Telegram (fragment or query). */
fun initDataFromUrl(url: String): String {
    val uri = Uri.parse(url)
    for (part in listOf(uri.encodedFragment, uri.encodedQuery)) {
        if (part.isNullOrBlank() || !part.contains("tgWebAppData")) continue
        val value = parseQuery(part)["tgWebAppData"]?.firstOrNull()?.trim().orEmpty()
        if (value.isNotEmpty() && value.contains("hash=")) return value
    }
    throw IllegalStateException("Telegram открыл игру без подписанного initData")
}

fun exchangeInitData(initData: String): String {
    val body = JSONObject().put("initData", initData).toString()
        .toRequestBody(json)
    val request = Request.Builder()
        .url(AUTH_URL)
        .post(body)
        .header("Accept", "application/json")
        .header("Content-Type", "application/json")
        .header("Origin", GAME_ORIGIN)
        .header("Referer", "$GAME_ORIGIN/")
        .header("User-Agent", BROWSER_UA)
        .build()
    http.newCall(request).execute().use { response ->
        val raw = response.body?.string().orEmpty()
        if (!response.isSuccessful) {
            throw IllegalStateException("игра не приняла вход Telegram: HTTP ${response.code}")
        }
        val payload = try {
            if (raw.isBlank()) JSONObject() else JSONObject(raw)
        } catch (_: Exception) {
            throw IllegalStateException("игра вернула не JSON")
        }
        val token = payload.optString("accessToken").trim()
        if (token.isEmpty()) throw IllegalStateException("игра не вернула ключ")
        return token
    }
}

/** Renew path without Telegram: saved JWT or one-line init_data.txt (advanced). */
fun renewFromFiles(root: File, log: (String) -> Unit): String {
    val tokenPath = tokenFile(root)
    val saved = readToken(tokenPath)
    if (tokenFresh(saved)) {
        log("Ключ из token.txt ещё действует")
        return saved
    }
    if (saved.isNotBlank()) {
        log("Ключ из token.txt устарел, обновляю…")
    }

    val initFile = File(root, "init_data.txt")
    if (initFile.isFile) {
        val initData = initFile.readText(Charsets.UTF_8).trim()
        if (initData.contains("hash=")) {
            log("Обмениваю init_data.txt на ключ игры…")
            val token = exchangeInitData(initData)
            writeToken(tokenPath, token)
            return token
        }
    }
    return ""
}

fun gameHostMatches(url: String): Boolean =
    Uri.parse(url).host?.lowercase() == GAME_HOST

private fun parseQuery(query: String): Map<String, List<String>> {
    val out = linkedMapOf<String, MutableList<String>>()
    for (piece in query.split("&")) {
        if (piece.isBlank()) continue
        val name = piece.substringBefore("=", piece)
        val raw = piece.substringAfter("=", "")
        val decoded = URLDecoder.decode(raw, Charsets.UTF_8.name())
        out.getOrPut(name) { mutableListOf() }.add(decoded)
    }
    return out
}