package madhouse.bot.event

import kotlinx.coroutines.delay
import madhouse.bot.engine.EngineRuntime
import madhouse.bot.engine.network.GameApi
import madhouse.bot.event.ny2027.Ny2027Module
import java.io.File

object EventRouter {
    private val modules: List<EventModule> = listOf(Ny2027Module)

    fun moduleFor(eventId: String): EventModule? =
        modules.firstOrNull { it.matches(eventId) }

    fun fightLoop(filesDir: File, stopped: () -> Boolean): EventCoroutineLoop {
        val module = moduleForActiveFight(filesDir)
        return module?.fightLoop(filesDir, stopped) ?: idleFightLoop(stopped)
    }

    fun giftLoop(filesDir: File, stopped: () -> Boolean): EventCoroutineLoop {
        val module = moduleForActiveFight(filesDir) ?: return idleFightLoop(stopped)
        return module.giftLoop(filesDir, stopped)
    }

    suspend fun refreshEvent(api: GameApi, filesDir: File): EventSnapshot {
        val current = api.obj("GET", "/api/events/current")
        val (eventId, base) = parseEventCurrent(current)
        if (eventId.isBlank()) {
            EngineRuntime.event.publish(base)
            return base
        }
        val module = moduleFor(eventId)
        if (module == null) {
            val unsupported = base.copy(
                error = "Эвент $eventId пока не поддерживается ботом",
            )
            EngineRuntime.event.publish(unsupported)
            return unsupported
        }
        return module.refresh(api, filesDir, base, eventId)
    }

    /**
     * Пока активен только NY-2027, циклы боя и рулетки всегда идут через него;
     * при смене [EventSnapshot.eventId] модуль подберётся в [refreshEvent].
     */
    private fun moduleForActiveFight(filesDir: File): EventModule? {
        val eventId = EngineRuntime.event.snapshot.value.eventId
        if (eventId.isNotBlank()) return moduleFor(eventId)
        return modules.firstOrNull()
    }

    private fun idleFightLoop(stopped: () -> Boolean): EventCoroutineLoop = EventCoroutineLoop {
        while (!stopped()) {
            delay(15_000)
        }
    }
}