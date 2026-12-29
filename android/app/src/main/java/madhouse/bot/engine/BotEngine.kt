package madhouse.bot.engine

import android.content.Context
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import madhouse.bot.auth.TelegramAuth
import madhouse.bot.auth.readToken
import madhouse.bot.auth.tokenFile
import madhouse.bot.event.EventRouter
import madhouse.bot.engine.domain.HospitalFightLoop
import madhouse.bot.engine.domain.HospitalSupplyLoop
import madhouse.bot.engine.domain.logEvent
import madhouse.bot.engine.domain.logHospitalCraft
import madhouse.bot.engine.domain.logHospitalFight
import madhouse.bot.engine.loop.BossRunner
import madhouse.bot.engine.network.GameApi
import madhouse.bot.engine.network.tokenFresh

object BotEngine {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile
    private var runner: BossRunner? = null
    private var thread: Thread? = null

    fun start(context: Context) {
        signalStop()
        val app = context.applicationContext
        val worker = BossRunner(app)
        runner = worker
        val work = Thread({
            EngineRuntime.onEngineStarting()
            EngineRuntime.bridge.postLog("Main", "Служба запущена, проверяю ключ…")
            try {
                val token = resolveToken(app)
                if (token.isBlank()) {
                    EngineRuntime.bridge.postLog(
                        "Main",
                        "Нет входа в игру. Открой Настройки: укажи Telegram (api_id, api_hash) или вставь ключ. " +
                                "Держи приложение на экране, если Telegram попросит код.",
                    )
                    EngineRuntime.bridge.postHaltAlert("Нет входа в игру")
                    EngineRuntime.bridge.postRunning(false)
                    return@Thread
                }
                EngineRuntime.bridge.postLog("Main", "Ключ есть, стартую движок…")
                val fightApi = GameApi(token, { renewToken(app) }, { worker.stop })
                val supplyApi = GameApi(token, { renewToken(app) }, { worker.stop })
                val fights = scope.launch {
                    try {
                        HospitalFightLoop(app.filesDir) { worker.stop }.run(fightApi)
                    } catch (error: CancellationException) {
                        throw error
                    } catch (error: Throwable) {
                        logHospitalFight("бой остановился: ${error.message ?: error.javaClass.simpleName}")
                    }
                }
                val supply = scope.launch {
                    try {
                        HospitalSupplyLoop(app.filesDir) { worker.stop }.run(supplyApi)
                    } catch (error: CancellationException) {
                        throw error
                    } catch (error: Throwable) {
                        logHospitalCraft("создание остановилось: ${error.message ?: error.javaClass.simpleName}")
                    }
                }
                val eventApi = GameApi(token, { renewToken(app) }, { worker.stop })
                val eventFight = scope.launch {
                    try {
                        EventRouter.fightLoop(app.filesDir) { worker.stop }.run(eventApi)
                    } catch (error: CancellationException) {
                        throw error
                    } catch (error: Throwable) {
                        logEvent("эвент остановился: ${error.message ?: error.javaClass.simpleName}")
                    }
                }
                val eventGiftApi = GameApi(token, { renewToken(app) }, { worker.stop })
                val eventGift = scope.launch {
                    try {
                        EventRouter.giftLoop(app.filesDir) { worker.stop }.run(eventGiftApi)
                    } catch (error: CancellationException) {
                        throw error
                    } catch (error: Throwable) {
                        logEvent("рулетка остановилась: ${error.message ?: error.javaClass.simpleName}")
                    }
                }
                try {
                    worker.run(token)
                } finally {
                    worker.stop = true
                    fights.cancel()
                    supply.cancel()
                    eventFight.cancel()
                    eventGift.cancel()
                }
            } catch (error: Throwable) {
                EngineRuntime.bridge.postLog(
                    "Main",
                    "Сбой запуска: ${error.message ?: error.javaClass.simpleName}"
                )
                EngineRuntime.bridge.postHaltAlert(
                    "Сбой запуска: ${error.message ?: error.javaClass.simpleName}",
                )
                EngineRuntime.bridge.postRunning(false)
            }
        }, "madhouse-kotlin")
        work.uncaughtExceptionHandler = Thread.UncaughtExceptionHandler { _, error ->
            EngineRuntime.bridge.postLog(
                "Main",
                "Поток упал: ${error.message ?: error.javaClass.simpleName}"
            )
            EngineRuntime.bridge.postHaltAlert(
                "Поток упал: ${error.message ?: error.javaClass.simpleName}",
            )
            EngineRuntime.bridge.postRunning(false)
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
        val log = { message: String -> EngineRuntime.bridge.postLog("Main", message) }
        return TelegramAuth.renew(context.applicationContext, log).trim()
    }

    private fun resolveToken(context: Context): String {
        val file = tokenFile(context.filesDir)
        val saved = readToken(file)
        if (tokenFresh(saved)) return saved
        val renewed = renewToken(context)
        if (renewed.isNotBlank()) return renewed
        if (saved.isNotBlank() && !saved.startsWith("paste ")) {
            EngineRuntime.bridge.postLog(
                "Main",
                "Автовход Telegram не удался — пробую сохранённый token.txt (если 401, обнови ключ)",
            )
            return saved
        }
        return ""
    }
}