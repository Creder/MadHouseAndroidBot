package madhouse.bot.event

import madhouse.bot.engine.network.GameApi
import java.io.File

suspend fun publishEvent(api: GameApi, filesDir: File): EventSnapshot =
    EventRouter.refreshEvent(api, filesDir)