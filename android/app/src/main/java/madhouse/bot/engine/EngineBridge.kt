package madhouse.bot.engine

import android.os.Handler
import android.os.Looper
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter



object EngineBridge {
    private val main = Handler(Looper.getMainLooper())
    private val _logs = MutableStateFlow<List<Pair<String, String>>>(emptyList())
    private val _battle = MutableStateFlow(0 to "Сейчас нет активного боя.\n")
    private val _engineRunning = MutableStateFlow(false)
    private val _sessionDrops = MutableStateFlow<List<String>>(emptyList())

    var formatter: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")

    val logs: StateFlow<List<Pair<String, String>>> = _logs.asStateFlow()
    val battle: StateFlow<Pair<Int, String>> = _battle.asStateFlow()
    val engineRunning: StateFlow<Boolean> = _engineRunning.asStateFlow()
    val sessionDrops: StateFlow<List<String>> = _sessionDrops.asStateFlow()

    @JvmStatic
    fun postLog(channel: String, line: String) {
        val fullLog = "["+ LocalDateTime.now().format(formatter) +"] " + line
        val append = {
            _logs.value = (_logs.value + (channel to fullLog)).takeLast(400)
        }
        if (Looper.myLooper() == Looper.getMainLooper()) append() else main.post(append)
    }

    @JvmStatic
    fun postBattle(revision: Int, text: String) {
        val set = { _battle.value = revision to text }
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
            _logs.value = (_logs.value + ("Drop" to stamp)).takeLast(400)
        }
        if (Looper.myLooper() == Looper.getMainLooper()) append() else main.post(append)
    }
}
