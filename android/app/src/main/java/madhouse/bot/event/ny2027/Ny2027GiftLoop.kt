package madhouse.bot.event.ny2027

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import madhouse.bot.data.BotConfig
import madhouse.bot.data.JsonConfig
import madhouse.bot.engine.EngineRuntime
import madhouse.bot.engine.domain.logEvent
import madhouse.bot.engine.network.ApiError
import madhouse.bot.engine.network.GameApi
import madhouse.bot.engine.network.Stopped
import madhouse.bot.engine.network.op
import madhouse.bot.event.EventCoroutineLoop
import madhouse.bot.event.EventFightSettings
import madhouse.bot.event.EventRouter
import madhouse.bot.event.EventSnapshot
import org.json.JSONObject
import java.io.File

private const val spinPauseMs = 2_500L
private const val idlePauseMs = 4_000L
private const val brokePauseMs = 12_000L

internal class Ny2027GiftLoop(
    private val filesDir: File,
    private val stopped: () -> Boolean,
) : EventCoroutineLoop {
    private var toldWait = ""

    override suspend fun run(api: GameApi) {
        while (!stopped()) {
            try {
                turn(api)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Stopped) {
                break
            } catch (error: Exception) {
                logEvent("рулетка: ${error.message ?: error.javaClass.simpleName}")
                delay(8_000)
            }
        }
    }

    private suspend fun turn(api: GameApi) {
        val settings = loadSettings()
        if (!settings.giftSpinEnabled) {
            toldWait = ""
            delay(idlePauseMs)
            return
        }
        val snapshot = EventRouter.refreshEvent(api, filesDir)
        if (snapshot.eventId.isNotBlank() && EventRouter.moduleFor(snapshot.eventId) == null) {
            delay(15_000)
            return
        }
        if (!snapshot.active || snapshot.eventId.isBlank()) {
            note(snapshot.error.ifBlank { "Сейчас нет активного эвента" })
            delay(15_000)
            return
        }
        if (snapshot.giftLoaded && snapshot.giftStatus.isNotBlank() && snapshot.giftStatus != "active") {
            note("Рулетка: эвент закрыт")
            delay(15_000)
            return
        }
        val currency = pickSpinCurrency(snapshot, settings) ?: run {
            note(waitReason(snapshot, settings))
            delay(brokePauseMs)
            return
        }
        toldWait = ""
        val path = giftPath(snapshot.eventId) + "/open"
        val body = JSONObject()
            .put("currency", currency)
            .put("operationId", op("event-gift"))
        val response = try {
            api.obj("POST", path, body)
        } catch (error: ApiError) {
            if (error.status == 429) {
                delay(2_000)
                return
            }
            val reason = apiFailureReason(error)
            logEvent("рулетка: не открылась ($currency): $reason")
            EventRouter.refreshEvent(api, filesDir)
            delay(6_000)
            return
        }
        val merged = snapshot.withGiftState(response)
        EngineRuntime.event.publish(merged)
        val prize = response.optJSONObject("receipt")?.optJSONObject("prize")
            ?: response.optJSONObject("last")?.optJSONObject("prize")
        if (prize != null) {
            logEvent("рулетка · $currency: ${ny2027GiftPrizeLine(prize)}")
            if (prize.optString("type") == "sack") {
                stopGiftSpinForWeapon()
            }
        } else {
            logEvent("рулетка: ответ без приза, обновил баланс")
        }
        delay(spinPauseMs)
    }

    private fun pickSpinCurrency(snapshot: EventSnapshot, settings: EventFightSettings): String? {
        if (snapshot.giftFree >= snapshot.giftCostFree) return "free"
        return when (settings.giftCurrency) {
            "dollar" -> if (snapshot.eventDollar >= snapshot.giftCostDollar) "dollar" else null
            else -> if (snapshot.flakes >= snapshot.giftCostFlakes) "flakes" else null
        }
    }

    private fun waitReason(snapshot: EventSnapshot, settings: EventFightSettings): String {
        if (snapshot.giftFree >= snapshot.giftCostFree) return ""
        val need = when (settings.giftCurrency) {
            "dollar" -> "купюр ${snapshot.giftCostDollar} (сейчас ${snapshot.eventDollar})"
            else -> "снежинок ${snapshot.giftCostFlakes} (сейчас ${snapshot.flakes})"
        }
        return "Рулетка: не хватает $need"
    }

    private fun note(text: String) {
        if (text.isBlank() || text == toldWait) return
        toldWait = text
        logEvent(text)
    }

    private fun stopGiftSpinForWeapon() {
        persistEventSettings { it.copy(giftSpinEnabled = false) }
        EngineRuntime.bridge.postAlert(
            "Рулетка эвента",
            "Выпало оружие «Мешок с подарками». Автоспин выключен.",
        )
        EngineRuntime.event.publishFight(
            "Эвент · рулетка · оружие",
            "Эвент · рулетка · оружие",
        )
        logEvent("рулетка: оружие — автоспин выключен")
    }

    private fun persistEventSettings(transform: (EventFightSettings) -> EventFightSettings) {
        val file = File(filesDir, BotConfig.FILE_NAME)
        val root = if (file.isFile) JSONObject(file.readText(Charsets.UTF_8)) else JSONObject()
        val next = transform(JsonConfig.parseEventSettings(root))
        root.put(
            "event",
            JSONObject()
                .put("enabled", JsonConfig.yesNo(next.enabled))
                .put("gift_spin_enabled", JsonConfig.yesNo(next.giftSpinEnabled))
                .put("gift_currency", next.giftCurrency),
        )
        file.writeText(root.toString(), Charsets.UTF_8)
    }

    private fun apiFailureReason(error: ApiError): String {
        val payload = error.payload
        if (payload is JSONObject) {
            val reason = payload.optString("reason").ifBlank { payload.optString("error") }
            if (reason.isNotBlank()) return reason
        }
        return error.message ?: "ошибка"
    }

    private fun loadSettings(): EventFightSettings {
        val file = File(filesDir, BotConfig.FILE_NAME)
        val root = if (!file.isFile) JSONObject() else JSONObject(file.readText(Charsets.UTF_8))
        return JsonConfig.parseEventSettings(root)
    }
}