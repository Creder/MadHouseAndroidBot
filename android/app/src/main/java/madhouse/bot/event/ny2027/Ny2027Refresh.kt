package madhouse.bot.event.ny2027

import madhouse.bot.event.EventSnapshot
import madhouse.bot.engine.EngineRuntime
import madhouse.bot.engine.network.GameApi
import java.io.File

internal suspend fun refreshNy2027(
    api: GameApi,
    filesDir: File,
    base: EventSnapshot,
    eventId: String,
): EventSnapshot {
    val santa = api.obj("GET", santaPath(eventId))
    var next = base.withSantaDossier(santa).withNy2027BonusProgress(filesDir)
    try {
        next = next.withGiftState(api.obj("GET", giftPath(eventId)))
    } catch (_: Exception) {
        // gift может быть недоступен — оставляем santa
    }
    EngineRuntime.event.publish(next)
    return next
}