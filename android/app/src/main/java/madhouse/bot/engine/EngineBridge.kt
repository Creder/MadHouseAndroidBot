package madhouse.bot.engine

import android.os.Handler
import android.os.Looper
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import madhouse.bot.data.BattleSnapshot
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter



object EngineBridge {
    private val main = Handler(Looper.getMainLooper())
    private val _logs = MutableStateFlow<List<Pair<LogChannel, String>>>(emptyList())
    private val _battle = MutableStateFlow(BattleSnapshot())
    private val _engineRunning = MutableStateFlow(false)
    private val _sessionDrops = MutableStateFlow<List<String>>(emptyList())

    var formatter: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")

    val logs: StateFlow<List<Pair<LogChannel, String>>> = _logs.asStateFlow()
    val battle: StateFlow<BattleSnapshot> = _battle.asStateFlow()
    val engineRunning: StateFlow<Boolean> = _engineRunning.asStateFlow()
    val sessionDrops: StateFlow<List<String>> = _sessionDrops.asStateFlow()

    @JvmStatic
    fun postLog(channel: LogChannel, line: String) {
        val fullLog = "["+ LocalDateTime.now().format(formatter) +"] " + line
        val append = {
            _logs.value = (_logs.value + (channel to fullLog)).takeLast(400)
        }
        if (Looper.myLooper() == Looper.getMainLooper()) append() else main.post(append)
    }

    /** Совместимость для вызовов со строковым каналом (имя enum). */
    @JvmStatic
    fun postLog(channel: String, line: String) {
        val resolved = LogChannel.entries.find { it.name == channel } ?: LogChannel.Main
        postLog(resolved, line)
    }

    @JvmStatic
    fun postBattle(snapshot: BattleSnapshot) {
        val set = { _battle.value = snapshot }
        if (Looper.myLooper() == Looper.getMainLooper()) set() else main.post(set)
    }

    @JvmStatic
    fun postRunning(running: Boolean) {
        val set = { _engineRunning.value = running }
        if (Looper.myLooper() == Looper.getMainLooper()) set() else main.post(set)
    }

    @JvmStatic
    fun clearSessionDrops() {
        val clear = { _sessionDrops.value = emptyList() }
        if (Looper.myLooper() == Looper.getMainLooper()) clear() else main.post(clear)
    }

    @JvmStatic
    fun postSessionDrop(line: String) {
        val stamp = "[" + LocalDateTime.now().format(formatter) + "] " + line
        val append = {
            _sessionDrops.value = (_sessionDrops.value + stamp).takeLast(500)
            _logs.value = (_logs.value + (LogChannel.Drop to stamp)).takeLast(400)
        }
        if (Looper.myLooper() == Looper.getMainLooper()) append() else main.post(append)
    }
}
