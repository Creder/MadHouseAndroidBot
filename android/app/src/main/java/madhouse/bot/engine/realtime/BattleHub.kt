package madhouse.bot.engine.realtime

import madhouse.bot.data.optBattleLeaderboard
import madhouse.bot.data.optBattleRoster
import madhouse.bot.engine.EngineRuntime
import madhouse.bot.engine.domain.logBattle
import madhouse.bot.engine.domain.parseUtc
import madhouse.bot.engine.domain.sleepMs
import madhouse.bot.engine.network.BROWSER_UA
import madhouse.bot.engine.network.GAME_BASE
import madhouse.bot.engine.network.GameApi
import madhouse.bot.engine.network.Stopped
import madhouse.bot.engine.network.n
import madhouse.bot.engine.network.obj
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

private const val RS = "\u001e"

class BattleHub(
    private val api: GameApi,
    private val stopped: () -> Boolean,
) {
    private val lock = Any()
    private val http = OkHttpClient.Builder().pingInterval(15, TimeUnit.SECONDS).build()

    private fun notifyWaiters() {
        @Suppress("PLATFORM_CLASS_MAPPED_TO_KOTLIN")
        (lock as Object).notifyAll()
    }

    private fun waitOnLock(millis: Long) {
        @Suppress("PLATFORM_CLASS_MAPPED_TO_KOTLIN")
        (lock as Object).wait(millis)
    }
    private var socket: WebSocket? = null
    private var ready = false
    private var everOnline = false
    private val rooms = linkedMapOf<String, String>()
    private val joined = mutableSetOf<String>()
    private val done = mutableMapOf<String, JSONObject>()
    private val rewards = mutableMapOf<String, JSONObject>()
    private val resync = mutableSetOf<String>()
    private val blocked = mutableSetOf<String>()
    private val calls = mutableMapOf<String, Pair<String, String?>>()
    private var seq = 0
    private var closed = false
    private val bossNames = mutableMapOf<Int, String>()

    fun name(id: Int, value: String) {
        bossNames[id] = value
    }

    fun arm(battleId: String) {
        val key = battleId.trim().lowercase()
        if (key.isEmpty()) return
        synchronized(lock) { rooms[key] = battleId.trim() }
        ensure()
        sendJoins()
    }

    fun leave(battleId: String) {
        val key = battleId.trim().lowercase()
        val original = synchronized(lock) {
            joined.remove(key)
            done.remove(key)
            rewards.remove(key)
            resync.remove(key)
            blocked.remove(key)
            rooms.remove(key)
        }
        if (original != null && ready) invoke(
            "LeaveBossBattle",
            JSONArray().put(original),
            null
        )
    }

    fun waitEvent(battleId: String, seconds: Double): JSONObject? {
        val key = battleId.trim().lowercase()
        val deadline = System.currentTimeMillis() + (seconds * 1000).toLong()
        synchronized(lock) {
            while (!closed) {
                if (stopped()) throw Stopped()
                done.remove(key)?.let { return it }
                val left = deadline - System.currentTimeMillis()
                if (left <= 0) return null
                waitOnLock(left)
            }
        }
        if (stopped()) throw Stopped()
        return null
    }

    fun rewardPayload(battleId: String): JSONObject? =
        synchronized(lock) { rewards[battleId.trim().lowercase()] }

    fun takeResync(battleId: String): Boolean =
        synchronized(lock) { resync.remove(battleId.trim().lowercase()) }

    fun takeBlocked(battleId: String): Boolean =
        synchronized(lock) { blocked.remove(battleId.trim().lowercase()) }

    fun close() {
        closed = true
        socket?.close(1000, null)
        synchronized(lock) { notifyWaiters() }
    }

    private fun ensure() {
        if (closed || socket != null) return
        api.ensureToken(false)
        val url = "wss://cargohustle.online/api/hubs/game?access_token=${
            java.net.URLEncoder.encode(
                api.token,
                "UTF-8"
            )
        }"
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", BROWSER_UA)
            .header("Origin", GAME_BASE)
            .build()
        socket = http.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                webSocket.send("""{"protocol":"json","version":1}$RS""")
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                text.split(RS).forEach { part ->
                    val chunk = part.trim()
                    if (chunk.isEmpty()) return@forEach
                    val message = try {
                        JSONObject(chunk)
                    } catch (_: Exception) {
                        return@forEach
                    }
                    onHub(webSocket, message)
                }
            }

            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                markDown(reconnect = true)
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                if (!closed && !stopped()) logBattle("канал боя: ${t.message ?: t.javaClass.simpleName}")
                markDown(reconnect = true)
            }
        })
    }

    private fun markDown(reconnect: Boolean) {
        val again = synchronized(lock) {
            ready = false
            joined.clear()
            if (reconnect) resync.addAll(rooms.keys)
            notifyWaiters()
            rooms.isNotEmpty() && !closed
        }
        socket = null
        if (again) {
            Thread {
                sleepMs(2000, stopped)
                if (!closed) ensure()
            }.start()
        }
    }

    private fun sendJoins() {
        val pending = synchronized(lock) {
            rooms.filterKeys { it !in joined }.onEach { joined.add(it.key) }.values.toList()
        }
        pending.forEach { invoke("JoinBossBattle", JSONArray().put(it), it.lowercase()) }
    }

    private fun invoke(target: String, args: JSONArray, battleKey: String?) {
        val id = synchronized(lock) {
            seq += 1
            val text = seq.toString()
            calls[text] = target to battleKey
            text
        }
        val body = JSONObject().put("type", 1).put("invocationId", id).put("target", target)
            .put("arguments", args)
        socket?.send(body.toString() + RS)
    }

    private fun onHub(webSocket: WebSocket, message: JSONObject) {
        when (message.optInt("type", -1)) {
            -1 -> if (!ready && !message.has("error")) {
                val first = synchronized(lock) {
                    val was = everOnline
                    everOnline = true
                    ready = true
                    if (was) resync.addAll(rooms.keys)
                    notifyWaiters()
                    !was
                }
                logBattle(if (first) "Канал боя подключён" else "Канал боя переподключился")
                sendJoins()
            }

            6 -> webSocket.send("""{"type":6}$RS""")
            3 -> onResult(message)
            1 -> if (message.optString("target") == "gameEvent") {
                val args = message.optJSONArray("arguments") ?: return
                for (i in 0 until args.length()) args.optJSONObject(i)?.let { onEvent(it) }
            }

            7 -> markDown(reconnect = true)
        }
    }

    private fun onResult(message: JSONObject) {
        val id = message.optString("invocationId")
        val (target, key) = synchronized(lock) { calls.remove(id) } ?: return
        val error = message.optString("error")
        if (error.isBlank()) return
        if (target == "JoinBossBattle" && key != null && "boss_room_forbidden" in error) {
            synchronized(lock) {
                blocked.add(key)
                notifyWaiters()
            }
            return
        }
        logBattle("канал боя отклонил $target: $error")
    }

    private fun JSONObject.optLongId(key: String): Long? {
        if (!has(key) || isNull(key)) return null
        return when (val raw = opt(key)) {
            is Int -> raw.toLong()
            is Long -> raw
            is Double -> raw.toLong()
            is String -> raw.toLongOrNull()
            else -> null
        }
    }

    private fun onEvent(event: JSONObject) {
        val kind = event.optString("type")
        val payload = event.obj("payload") ?: event
        val battleId =
            (payload.optString("battleId").ifBlank { event.optString("battleId") }).lowercase()
        if (kind == "boss.room.state") {
            note(payload)
        }
        if (kind == "boss.room.settled") {
            EngineRuntime.player.noteFight(payload)
            if (battleId.isNotBlank()) synchronized(lock) { rewards[battleId] = payload }
        }
        val status = payload.optString("status").lowercase()
        val finished = kind == "boss.room.settled" ||
            (kind == "boss.room.state" && status.isNotBlank() && status != "active")
        if (!finished || battleId.isBlank()) return
        synchronized(lock) {
            if (battleId !in rooms) return
            done[battleId] = event
            notifyWaiters()
        }
    }

    private fun note(payload: JSONObject) {
        ServerClock.note(parseUtc(payload.optString("serverTimeUtc")))
        val bossId = payload.n("bossId")
        val name = bossId?.let { bossNames[it] }
        val title = name ?: bossId?.let { "босс #$it" }
        EngineRuntime.battlePanel.show(
            title,
            payload.n("bossHealth"),
            payload.n("bossMaxHealth"),
            payload.optBattleRoster(),
            selfHealth = payload.n("playerHealth"),
            leaderboard = payload.optBattleLeaderboard(),
            leaderPlayerId = payload.optLongId("leaderPlayerId"),
        )
    }
}
