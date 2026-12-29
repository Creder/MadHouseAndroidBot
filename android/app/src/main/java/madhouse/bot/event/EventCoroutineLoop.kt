package madhouse.bot.event

import madhouse.bot.engine.network.GameApi

/** Долгий цикл эвента в своей корутине ([BotEngine]). */
fun interface EventCoroutineLoop {
    suspend fun run(api: GameApi)
}