package madhouse.bot.engine

import android.content.Context
import madhouse.bot.auth.TelegramAuth
import madhouse.bot.auth.readToken
import madhouse.bot.auth.tokenFile
import madhouse.bot.engine.loop.BossRunner
import madhouse.bot.engine.EngineRuntime
import madhouse.bot.engine.network.tokenFresh

object BotEngine {
    @Volatile private var runner: BossRunner? = null
    private var thread: Thread? = null

    fun start(context: Context) {
        signalStop()
        val app = context.applicationContext
        val worker = BossRunner(app)
        runner = worker
        val work = Thread({
            EngineRuntime.onEngineStarting()
            EngineBridge.postLog("Main", "Служба запущена, проверяю ключ…")
            try {
                val token = resolveToken(app)
                if (token.isBlank()) {
                    EngineBridge.postLog(
                        "Main",
                        "Нет входа в игру. Открой Настройки: укажи Telegram (api_id, api_hash) или вставь ключ. " +
                            "Держи приложение на экране, если Telegram попросит код.",
                    )
                    EngineBridge.postRunning(false)
                    return@Thread
                }
                EngineBridge.postLog("Main", "Ключ есть, стартую движок…")
                worker.run(token)
            } catch (error: Throwable) {
                EngineBridge.postLog("Main", "Сбой запуска: ${error.message ?: error.javaClass.simpleName}")
                EngineBridge.postRunning(false)
            }
        }, "madhouse-kotlin")
        work.uncaughtExceptionHandler = Thread.UncaughtExceptionHandler { _, error ->
            EngineBridge.postLog("Main", "Поток упал: ${error.message ?: error.javaClass.simpleName}")
            EngineBridge.postRunning(false)
        }
        thread = work
        work.start()
    }

    fun stop(context: Context) {
        signalStop()
        thread?.join(8000)
        thread = null
        runner = null
        EngineRuntime.onEngineStopped()
    }

    private fun signalStop() {
        runner?.stop = true
    }

    fun freshToken(context: Context): String = resolveToken(context)

    fun renewToken(context: Context): String {
        val log = { message: String -> EngineBridge.postLog("Main", message) }
        return TelegramAuth.renew(context.applicationContext, log).trim()
    }

    private fun resolveToken(context: Context): String {
        val file = tokenFile(context.filesDir)
        val saved = readToken(file)
        if (tokenFresh(saved)) return saved
        val renewed = renewToken(context)
        if (renewed.isNotBlank()) return renewed
        if (saved.isNotBlank() && !saved.startsWith("paste ")) {
            EngineBridge.postLog(
                "Main",
                "Автовход Telegram не удался — пробую сохранённый token.txt (если 401, обнови ключ)",
            )
            return saved
        }
        return ""
    }
}