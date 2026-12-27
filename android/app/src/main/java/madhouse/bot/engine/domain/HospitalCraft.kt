package madhouse.bot.engine.domain

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import madhouse.bot.data.BotConfig
import madhouse.bot.data.HospitalCraftPick
import madhouse.bot.data.HospitalCraftSettings
import madhouse.bot.data.HospitalCrewPick
import madhouse.bot.data.HospitalProductSpec
import madhouse.bot.data.HospitalProductView
import madhouse.bot.data.HospitalSnapshot
import madhouse.bot.data.JsonConfig
import madhouse.bot.data.formatHospitalDuration
import madhouse.bot.data.hospitalCraftProducts
import madhouse.bot.data.hospitalOrderReady
import madhouse.bot.data.hospitalStateOf
import madhouse.bot.data.hospitalTitle
import madhouse.bot.data.parseHospitalSnapshot
import madhouse.bot.data.withCatalog
import madhouse.bot.data.resolveHospitalAmount
import madhouse.bot.data.resolveSortieDuration
import madhouse.bot.data.resolveSortieProduct
import madhouse.bot.engine.EngineRuntime
import madhouse.bot.engine.network.GameApi
import madhouse.bot.engine.network.Stopped
import madhouse.bot.engine.network.op
import org.json.JSONObject
import java.io.File
import java.time.Instant

fun publishHospital(payload: JSONObject) {
    val state = hospitalStateOf(payload)
    state.optJSONObject("player")?.let { EngineRuntime.player.noteFight(it) }
    val parsed = parseHospitalSnapshot(state)
    EngineRuntime.hospital.publish(parsed.withCatalog(EngineRuntime.hospital.catalog.value, state))
}

fun runHospitalCraft(api: GameApi, settings: HospitalCraftSettings, stopped: () -> Boolean) {
    if (!settings.supplyEnabled()) return
    if (stopped()) throw Stopped()
    var state = hospitalStateOf(api.obj("GET", "/api/clan-hub/state"))
    publishHospital(state)
    EngineRuntime.hospital.postActivity("Лечебница · создание")
    for (spec in hospitalCraftProducts) {
        if (stopped()) throw Stopped()
        val pick = settings.pick(spec.id)
        if (!pick.enabled) continue
        state = stepHospital(state, spec.title) { advanceHospital(api, state, spec, pick) }
    }
    for (spec in hospitalCraftProducts) {
        if (stopped()) throw Stopped()
        val pick = settings.pick(spec.id)
        if (!pick.resources) continue
        state = stepHospital(state, spec.title) { assembleHospital(api, state, spec) }
    }
    for (index in madhouse.bot.data.hospitalCrewUnlockLevels.indices) {
        if (stopped()) throw Stopped()
        val pick = settings.crew(index)
        if (!pick.enabled) continue
        state = stepHospital(state, "Бригада ${index + 1}") { advanceCrew(api, state, index, pick) }
    }
}

private fun stepHospital(current: JSONObject, title: String, block: () -> JSONObject): JSONObject {
    return try {
        val next = block()
        publishHospital(next)
        next
    } catch (error: Stopped) {
        throw error
    } catch (error: Exception) {
        if (title.startsWith("Бригада")) {
            logHospitalCrew("$title: ${error.message ?: error.javaClass.simpleName}")
        } else {
            logHospitalCraft("$title: ${error.message ?: error.javaClass.simpleName}")
        }
        current
    }
}

private fun advanceHospital(
    api: GameApi,
    state: JSONObject,
    spec: HospitalProductSpec,
    pick: HospitalCraftPick,
): JSONObject {
    val product = parseHospitalSnapshot(state).products.find { it.id == spec.id } ?: return state
    if (!product.unlocked || product.packs.isEmpty()) return state
    val amount = resolveHospitalAmount(pick.amount, product.packs.map { it.amount })
    if (amount <= 0) return state
    val order = product.order
    if (order != null) {
        if (order.productId.isNotBlank() && order.productId != spec.id) {
            logHospitalCraft("${spec.title}: комната занята «${hospitalTitle(order.productId)}»")
            return state
        }
        if (!hospitalOrderReady(order)) return state
        val collected = collectHospital(api, spec, product.buildingKey, state)
        val again = parseHospitalSnapshot(collected).products.find { it.id == spec.id }
        if (again == null || again.order != null || again.packs.isEmpty()) return collected
        val nextAmount = resolveHospitalAmount(pick.amount, again.packs.map { it.amount })
        if (nextAmount <= 0) return collected
        return startHospital(api, spec, again, nextAmount, pick.amount, collected)
    }
    return startHospital(api, spec, product, amount, pick.amount, state)
}

private fun startHospital(
    api: GameApi,
    spec: HospitalProductSpec,
    product: HospitalProductView,
    amount: Int,
    saved: Int,
    previous: JSONObject,
): JSONObject {
    val response = api.obj(
        "POST",
        "/api/clan-hub/orders/start",
        JSONObject()
            .put("operationId", op("hub-${spec.id}"))
            .put("buildingKey", product.buildingKey)
            .put("productId", spec.id)
            .put("amount", amount),
    )
    if (response.opt("success") == false) {
        logHospitalCraft("${spec.title}: не запустил пачку: ${response.optString("error").ifBlank { "отказ" }}")
        return previous
    }
    val seconds = product.packs.find { it.amount == amount }?.seconds ?: amount * product.craftSeconds
    val shifted = if (saved > 0 && saved != amount) ", в настройках было $saved" else ""
    logHospitalCraft("${spec.title}: пачка $amount за ${formatHospitalDuration(seconds)}$shifted")
    return hospitalStateOf(response)
}

private fun collectHospital(
    api: GameApi,
    spec: HospitalProductSpec,
    buildingKey: String,
    previous: JSONObject,
): JSONObject {
    val response = api.obj(
        "POST",
        "/api/clan-hub/orders/collect",
        JSONObject()
            .put("operationId", op("hub-${spec.id}-take"))
            .put("buildingKey", buildingKey),
    )
    if (response.opt("success") == false) {
        logHospitalCraft("${spec.title}: не забрал: ${response.optString("error").ifBlank { "отказ" }}")
        return previous
    }
    val result = response.optJSONObject("result")
    val got = result?.optInt("amount", 0) ?: 0
    val extra = result?.optInt("extra", 0) ?: 0
    val count = result?.optInt("count", -1) ?: -1
    val bonus = if (extra > 0) ", бонус $extra" else ""
    val stock = if (count >= 0) ", на складе $count" else ""
    logHospitalCraft("${spec.title}: забрал $got$bonus$stock")
    return hospitalStateOf(response)
}

private fun assembleHospital(api: GameApi, state: JSONObject, spec: HospitalProductSpec): JSONObject {
    val product = parseHospitalSnapshot(state).products.find { it.id == spec.id } ?: return state
    if (!product.unlocked || product.ingredientHave <= 0) return state
    val amount = product.ingredientHave
    val response = api.obj(
        "POST",
        "/api/clan-hub/products/assemble",
        JSONObject()
            .put("operationId", op("hub-${spec.id}-res"))
            .put("productId", spec.id)
            .put("amount", amount),
    )
    if (response.opt("success") == false) {
        logHospitalCraft("${spec.title}: не собрал за ресурсы: ${response.optString("error").ifBlank { "отказ" }}")
        return state
    }
    val result = response.optJSONObject("result")
    val got = result?.optInt("amount", amount) ?: amount
    val extra = result?.optInt("extra", 0) ?: 0
    val count = result?.optInt("count", -1) ?: -1
    val bonus = if (extra > 0) ", бонус $extra" else ""
    val stock = if (count >= 0) ", на складе $count" else ""
    logHospitalCraft("${spec.title}: за ресурсы $got$bonus$stock")
    return hospitalStateOf(response)
}

private fun advanceCrew(
    api: GameApi,
    state: JSONObject,
    index: Int,
    pick: HospitalCrewPick,
): JSONObject {
    val crew = parseHospitalSnapshot(state).gate.crews.getOrNull(index) ?: return state
    if (!crew.unlocked) return state
    return when (crew.state) {
        "out", "raid" -> state
        "back" -> {
            val collected = collectCrew(api, index, state)
            val again = parseHospitalSnapshot(collected).gate.crews.getOrNull(index)
            if (again == null || again.state != "post") collected else sendCrew(api, index, pick, collected)
        }
        "post" -> sendCrew(api, index, pick, state)
        else -> state
    }
}

private fun sendCrew(api: GameApi, index: Int, pick: HospitalCrewPick, previous: JSONObject): JSONObject {
    val gate = parseHospitalSnapshot(previous).gate
    val productId = resolveSortieProduct(pick.productId)
    val durationMs = resolveSortieDuration(pick.durationMs, gate.level)
    if (durationMs <= 0) return previous
    val response = api.obj(
        "POST",
        "/api/clan-hub/gate/sorties/start",
        JSONObject()
            .put("operationId", op("hub-crew-$index"))
            .put("productId", productId)
            .put("durationMs", durationMs)
            .put("crew", index),
    )
    if (response.opt("success") == false) {
        logHospitalCrew("Бригада ${index + 1}: не ушла: ${response.optString("error").ifBlank { "отказ" }}")
        return previous
    }
    val result = response.optJSONObject("result")
    val amount = result?.optInt("amount", 0) ?: 0
    val shifted = if (pick.durationMs > 0 && pick.durationMs != durationMs) ", в настройках был другой срок" else ""
    logHospitalCrew(
        "Бригада ${index + 1}: ${hospitalTitle(productId)} на ${formatHospitalDuration((durationMs / 1000).toInt())}, ждёт $amount$shifted",
    )
    return hospitalStateOf(response)
}

private fun collectCrew(api: GameApi, index: Int, previous: JSONObject): JSONObject {
    val response = api.obj(
        "POST",
        "/api/clan-hub/gate/sorties/collect",
        JSONObject()
            .put("operationId", op("hub-crew-$index-take"))
            .put("crew", index),
    )
    if (response.opt("success") == false) {
        logHospitalCrew("Бригада ${index + 1}: не забрала добычу: ${response.optString("error").ifBlank { "отказ" }}")
        return previous
    }
    val result = response.optJSONObject("result")
    val got = result?.optInt("amount", 0) ?: 0
    val stored = result?.optInt("stored", -1) ?: -1
    val lost = result?.optInt("lost", 0) ?: 0
    val stock = if (stored >= 0) ", на склад $stored" else ""
    val drop = if (lost > 0) ", потеряла $lost" else ""
    logHospitalCrew("Бригада ${index + 1}: принесла $got$stock$drop")
    return hospitalStateOf(response)
}

/**
 * Сбор оружия и бригад идёт своей корутиной и не ждёт бои основной игры.
 */
class HospitalSupplyLoop(
    private val filesDir: File,
    private val stopped: () -> Boolean,
) {
    suspend fun run(api: GameApi) {
        while (!stopped()) {
            val wait = try {
                pass(api)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Stopped) {
                break
            } catch (error: Exception) {
                logHospitalCraft("создание: ${error.message ?: error.javaClass.simpleName}")
                supplyPollMs
            }
            delay(wait)
        }
    }

    private fun pass(api: GameApi): Long {
        val settings = loadSettings()
        runHospitalBuild(api, stopped)
        if (settings.supplyEnabled()) {
            runHospitalCraft(api, settings, stopped)
        }
        return waitAfter(EngineRuntime.hospital.snapshot.value)
    }

    private fun loadSettings(): HospitalCraftSettings {
        val file = File(filesDir, BotConfig.FILE_NAME)
        val root = if (!file.isFile) JSONObject() else JSONObject(file.readText(Charsets.UTF_8))
        return JsonConfig.parseHospitalCraft(root)
    }
}

private const val supplyPollMs = 20_000L

private fun waitAfter(snapshot: HospitalSnapshot): Long {
    val now = System.currentTimeMillis()
    var soonest = Long.MAX_VALUE
    for (product in snapshot.products) {
        val end = endMillis(product.order?.endsAt) ?: continue
        if (end + 2_000L < soonest) soonest = end + 2_000L
    }
    for (crew in snapshot.gate.crews) {
        if (crew.state != "out" && crew.state != "back") continue
        val end = endMillis(crew.endsAt) ?: continue
        if (end + 2_000L < soonest) soonest = end + 2_000L
    }
    snapshot.job?.endsAt?.let { iso ->
        val end = endMillis(iso) ?: return@let
        if (end + 2_000L < soonest) soonest = end + 2_000L
    }
    if (soonest == Long.MAX_VALUE) return supplyPollMs
    return (soonest - now).coerceIn(2_000L, supplyPollMs)
}

private fun endMillis(iso: String?): Long? {
    if (iso.isNullOrBlank()) return null
    return try {
        Instant.parse(iso).toEpochMilli()
    } catch (_: Exception) {
        null
    }
}
