package madhouse.bot.event.ny2027

import madhouse.bot.event.EventCoroutineLoop
import madhouse.bot.event.EventModule
import madhouse.bot.event.EventSnapshot
import madhouse.bot.engine.network.GameApi
import java.io.File

object Ny2027Module : EventModule {
    override val id: String = "ny2027"

    override fun matches(eventId: String): Boolean =
        eventId.contains("ny-2027", ignoreCase = true)

    override suspend fun refresh(
        api: GameApi,
        filesDir: File,
        base: EventSnapshot,
        eventId: String,
    ): EventSnapshot = refreshNy2027(api, filesDir, base, eventId)

    override fun fightLoop(filesDir: File, stopped: () -> Boolean): EventCoroutineLoop =
        Ny2027FightLoop(filesDir, stopped)

    override fun giftLoop(filesDir: File, stopped: () -> Boolean): EventCoroutineLoop =
        Ny2027GiftLoop(filesDir, stopped)
}