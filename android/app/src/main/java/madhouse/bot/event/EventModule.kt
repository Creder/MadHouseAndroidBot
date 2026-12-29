package madhouse.bot.event

import madhouse.bot.engine.network.GameApi
import java.io.File

interface EventModule {
    val id: String

    fun matches(eventId: String): Boolean

    suspend fun refresh(
        api: GameApi,
        filesDir: File,
        base: EventSnapshot,
        eventId: String,
    ): EventSnapshot

    fun fightLoop(filesDir: File, stopped: () -> Boolean): EventCoroutineLoop

    fun giftLoop(filesDir: File, stopped: () -> Boolean): EventCoroutineLoop
}