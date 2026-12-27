package madhouse.bot.engine.domain

import madhouse.bot.data.HospitalUpgradeCatalog
import madhouse.bot.data.hospitalBuildingTitle
import madhouse.bot.data.hospitalBuildingViews
import madhouse.bot.data.hospitalJobReady
import madhouse.bot.data.hospitalJobsOf
import madhouse.bot.data.hospitalStateOf
import madhouse.bot.data.parseHospitalUpgradeCatalog
import madhouse.bot.engine.EngineRuntime
import madhouse.bot.engine.network.ApiError
import madhouse.bot.engine.network.GameApi
import madhouse.bot.engine.network.Stopped
import madhouse.bot.engine.network.op
import org.json.JSONObject

fun ensureHospitalCatalog(api: GameApi, version: String) {
    val current = EngineRuntime.hospital.catalog.value
    if (current.loaded && (version.isBlank() || current.version == version)) return
    val payload = api.obj("GET", "/api/clan-hub/catalog")
    val parsed = parseHospitalUpgradeCatalog(payload)
    if (parsed.loaded) EngineRuntime.hospital.publishCatalog(parsed)
}

fun runHospitalBuild(api: GameApi, stopped: () -> Boolean): JSONObject {
    if (stopped()) throw Stopped()
    var state = hospitalStateOf(api.obj("GET", "/api/clan-hub/state"))
    ensureHospitalCatalog(api, state.opt("catalogVersion")?.toString()?.trim().orEmpty())
    publishHospital(state)
    state = finishReadyHospitalJobs(api, state, stopped)
    if (stopped()) throw Stopped()
    val views = hospitalBuildingViews(state, EngineRuntime.hospital.catalog.value)
    val busy = hospitalJobsOf(state).any { !hospitalJobReady(it.endsAt) }
    if (busy) {
        val job = hospitalJobsOf(state).first { !hospitalJobReady(it.endsAt) }
        EngineRuntime.hospital.postActivity("Лечебница · улучшаю ${job.title}")
        publishHospital(state)
        return state
    }
    val next = views.filter { it.ready }.minWithOrNull(
        compareBy<madhouse.bot.data.HospitalBuildingView> { it.level }.thenBy { it.key },
    )
    if (next == null) {
        if (EngineRuntime.hospital.fightNotify.value.isBlank()) {
            EngineRuntime.hospital.postActivity("Лечебница · жду ресурсы на постройки")
        }
        publishHospital(state)
        return state
    }
    val started = try {
        api.obj(
            "POST",
            "/api/clan-hub/upgrades/start",
            JSONObject()
                .put("operationId", op("hub-build"))
                .put("buildingKey", next.key),
        )
    } catch (error: ApiError) {
        logHospitalBuild("${next.title}: не начал улучшение: ${error.message ?: "ошибка"}")
        publishHospital(state)
        return state
    }
    if (started.opt("success") == false) {
        logHospitalBuild("${next.title}: не начал улучшение: ${started.optString("error").ifBlank { "отказ" }}")
        publishHospital(state)
        return state
    }
    val result = started.optJSONObject("result")
    val level = result?.optInt("level", next.nextLevel ?: (next.level + 1)) ?: (next.nextLevel ?: (next.level + 1))
    logHospitalBuild("${next.title}: начал улучшение до $level ур.")
    val after = hospitalStateOf(started)
    EngineRuntime.hospital.postActivity("Лечебница · улучшаю ${next.title}")
    publishHospital(after)
    return after
}

private fun finishReadyHospitalJobs(api: GameApi, state: JSONObject, stopped: () -> Boolean): JSONObject {
    var current = state
    for (job in hospitalJobsOf(current)) {
        if (stopped()) throw Stopped()
        if (!hospitalJobReady(job.endsAt)) continue
        val finished = try {
            api.obj(
                "POST",
                "/api/clan-hub/upgrades/finish",
                JSONObject().put("buildingKey", job.buildingKey),
            )
        } catch (error: ApiError) {
            logHospitalBuild("${hospitalBuildingTitle(job.buildingKey)}: не завершил улучшение: ${error.message ?: "ошибка"}")
            continue
        }
        if (finished.opt("success") == false) {
            logHospitalBuild(
                "${hospitalBuildingTitle(job.buildingKey)}: не завершил улучшение: ${finished.optString("error").ifBlank { "отказ" }}",
            )
            continue
        }
        logHospitalBuild("${hospitalBuildingTitle(job.buildingKey)}: улучшение до ${job.level} ур. готово")
        current = hospitalStateOf(finished)
        publishHospital(current)
    }
    return current
}
