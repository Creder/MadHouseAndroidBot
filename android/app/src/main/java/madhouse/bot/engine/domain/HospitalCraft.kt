package madhouse.bot.engine.domain

import madhouse.bot.data.HospitalCraftPick
import madhouse.bot.data.HospitalCraftSettings
import madhouse.bot.data.HospitalProductSpec
import madhouse.bot.data.HospitalProductView
import madhouse.bot.data.formatHospitalDuration
import madhouse.bot.data.hospitalCraftProducts
import madhouse.bot.data.hospitalOrderReady
import madhouse.bot.data.hospitalStateOf
import madhouse.bot.data.hospitalTitle
import madhouse.bot.data.parseHospitalSnapshot
import madhouse.bot.data.resolveHospitalAmount
import madhouse.bot.engine.EngineRuntime
import madhouse.bot.engine.network.GameApi
import madhouse.bot.engine.network.Stopped
import madhouse.bot.engine.network.op
import org.json.JSONObject

fun publishHospital(payload: JSONObject) {
    val state = hospitalStateOf(payload)
    state.optJSONObject("player")?.let { EngineRuntime.player.noteFight(it) }
    EngineRuntime.hospital.publish(parseHospitalSnapshot(state))
}

fun runHospitalCraft(api: GameApi, settings: HospitalCraftSettings, stopped: () -> Boolean) {
    if (!settings.anyEnabled()) return
    if (stopped()) throw Stopped()
    setEngineActivity("Лечебница")
    var state = hospitalStateOf(api.obj("GET", "/api/clan-hub/state"))
    publishHospital(state)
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
}

private fun stepHospital(current: JSONObject, title: String, block: () -> JSONObject): JSONObject {
    return try {
        val next = block()
        publishHospital(next)
        next
    } catch (error: Stopped) {
        throw error
    } catch (error: Exception) {
        logHospital("$title: ${error.message ?: error.javaClass.simpleName}")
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
            logHospital("${spec.title}: комната занята «${hospitalTitle(order.productId)}»")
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
        logHospital("${spec.title}: не запустил пачку: ${response.optString("error").ifBlank { "отказ" }}")
        return previous
    }
    val seconds = product.packs.find { it.amount == amount }?.seconds ?: amount * product.craftSeconds
    val shifted = if (saved > 0 && saved != amount) ", в настройках было $saved" else ""
    logHospital("${spec.title}: пачка $amount за ${formatHospitalDuration(seconds)}$shifted")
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
        logHospital("${spec.title}: не забрал: ${response.optString("error").ifBlank { "отказ" }}")
        return previous
    }
    val result = response.optJSONObject("result")
    val got = result?.optInt("amount", 0) ?: 0
    val extra = result?.optInt("extra", 0) ?: 0
    val count = result?.optInt("count", -1) ?: -1
    val bonus = if (extra > 0) ", бонус $extra" else ""
    val stock = if (count >= 0) ", на складе $count" else ""
    logHospital("${spec.title}: забрал $got$bonus$stock")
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
        logHospital("${spec.title}: не собрал за ресурсы: ${response.optString("error").ifBlank { "отказ" }}")
        return state
    }
    val result = response.optJSONObject("result")
    val got = result?.optInt("amount", amount) ?: amount
    val extra = result?.optInt("extra", 0) ?: 0
    val count = result?.optInt("count", -1) ?: -1
    val bonus = if (extra > 0) ", бонус $extra" else ""
    val stock = if (count >= 0) ", на складе $count" else ""
    logHospital("${spec.title}: за ресурсы $got$bonus$stock")
    return hospitalStateOf(response)
}
