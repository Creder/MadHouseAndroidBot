package madhouse.bot.engine

import kotlinx.coroutines.flow.StateFlow
import madhouse.bot.data.BattleSnapshot
import java.time.format.DateTimeFormatter

/** Фасад для worker-потока; состояние живёт в [EngineRuntime.bridge]. */
object EngineBridge {
    val logs: StateFlow<List<Pair<LogChannel, String>>> get() = EngineRuntime.bridge.logs
    val battle: StateFlow<BattleSnapshot> get() = EngineRuntime.bridge.battle
    val engineRunning: StateFlow<Boolean> get() = EngineRuntime.bridge.engineRunning
    val sessionDrops: StateFlow<List<String>> get() = EngineRuntime.bridge.sessionDrops

    var formatter: DateTimeFormatter
        get() = EngineRuntime.bridge.formatter
        set(value) {
            EngineRuntime.bridge.formatter = value
        }

    @JvmStatic
    fun postLog(channel: LogChannel, line: String) = EngineRuntime.bridge.postLog(channel, line)

    @JvmStatic
    fun postLog(channel: String, line: String) = EngineRuntime.bridge.postLog(channel, line)

    @JvmStatic
    fun postBattle(snapshot: BattleSnapshot) = EngineRuntime.bridge.postBattle(snapshot)

    @JvmStatic
    fun postRunning(running: Boolean) = EngineRuntime.bridge.postRunning(running)

    @JvmStatic
    fun clearSessionDrops() = EngineRuntime.bridge.clearSessionDrops()

    @JvmStatic
    fun postSessionDrop(line: String) = EngineRuntime.bridge.postSessionDrop(line)
}