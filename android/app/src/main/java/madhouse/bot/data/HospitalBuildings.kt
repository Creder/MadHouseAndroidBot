package madhouse.bot.data

import org.json.JSONArray
import org.json.JSONObject

data class HospitalBuildingSpec(
    val key: String,
    val title: String,
)

val hospitalBuildings = listOf(
    HospitalBuildingSpec("A", "Штаб"),
    HospitalBuildingSpec("WS", "Мастерская"),
    HospitalBuildingSpec("NR", "Медцентр"),
    HospitalBuildingSpec("WR", "Лаборатория ядов"),
    HospitalBuildingSpec("PW", "Электростанция"),
    HospitalBuildingSpec("GT", "Ворота"),
    HospitalBuildingSpec("BK", "Банк"),
    HospitalBuildingSpec("WL", "Трофейная"),
    HospitalBuildingSpec("HT", "Яма"),
)

const val hospitalMaxBuildingLevel = 10

data class HospitalNeed(
    val resourceId: Int,
    val amount: Int,
    val have: Int,
) {
    val enough: Boolean get() = have >= amount
    val title: String get() = hospitalLootName("", resourceId)
}

data class HospitalUpgradeOffer(
    val level: Int,
    val durationMs: Long,
    val requirements: List<Pair<Int, Int>>,
)

data class HospitalUpgradeCatalog(
    val version: String = "",
    val loaded: Boolean = false,
    val offers: Map<String, Map<Int, HospitalUpgradeOffer>> = emptyMap(),
) {
    fun offer(buildingKey: String, level: Int): HospitalUpgradeOffer? =
        offers[buildingKey]?.get(level)
}

data class HospitalBuildJob(
    val buildingKey: String,
    val title: String,
    val level: Int,
    val endsAt: String,
)

data class HospitalBuildingView(
    val key: String,
    val title: String,
    val level: Int,
    val nextLevel: Int?,
    val requirements: List<HospitalNeed>,
    val durationMs: Long,
    val upgrading: Boolean,
    val endsAt: String,
    val ready: Boolean,
    val blockReason: String,
)

fun hospitalBuildingTitle(key: String): String =
    hospitalBuildings.find { it.key == key }?.title ?: key

fun parseHospitalUpgradeCatalog(payload: JSONObject): HospitalUpgradeCatalog {
    val version = payload.opt("version")?.toString()?.trim().orEmpty()
    val buildings = payload.optJSONArray("buildings") ?: JSONArray()
    val offers = linkedMapOf<String, Map<Int, HospitalUpgradeOffer>>()
    for (index in 0 until buildings.length()) {
        val row = buildings.optJSONObject(index) ?: continue
        val key = row.optString("key")
        if (key.isBlank()) continue
        val upgrades = row.optJSONArray("upgrades") ?: continue
        val byLevel = linkedMapOf<Int, HospitalUpgradeOffer>()
        for (upgradeIndex in 0 until upgrades.length()) {
            val upgrade = upgrades.optJSONObject(upgradeIndex) ?: continue
            val level = upgrade.optInt("level", 0)
            if (level < 2) continue
            val requirements = mutableListOf<Pair<Int, Int>>()
            val needs = upgrade.optJSONArray("requirements")
            if (needs != null) {
                for (needIndex in 0 until needs.length()) {
                    val need = needs.optJSONObject(needIndex) ?: continue
                    val resourceId = need.optInt("resourceId", 0)
                    val amount = need.optInt("amount", 0)
                    if (resourceId > 0 && amount > 0) requirements.add(resourceId to amount)
                }
            }
            byLevel[level] = HospitalUpgradeOffer(
                level = level,
                durationMs = upgrade.optLong("durationMs", 0L).coerceAtLeast(0L),
                requirements = requirements,
            )
        }
        offers[key] = byLevel
    }
    return HospitalUpgradeCatalog(
        version = version,
        loaded = version.isNotBlank() && offers.isNotEmpty(),
        offers = offers,
    )
}

fun hospitalStockOf(state: JSONObject): Map<Int, Int> {
    val stock = state.optJSONObject("stock") ?: return emptyMap()
    val out = mutableMapOf<Int, Int>()
    val keys = stock.keys()
    while (keys.hasNext()) {
        val key = keys.next()
        val id = key.toIntOrNull() ?: continue
        out[id] = stock.optInt(key, 0).coerceAtLeast(0)
    }
    return out
}

fun hospitalJobsOf(state: JSONObject): List<HospitalBuildJob> {
    val jobs = state.optJSONArray("jobs") ?: return emptyList()
    val out = mutableListOf<HospitalBuildJob>()
    for (index in 0 until jobs.length()) {
        val row = jobs.optJSONObject(index) ?: continue
        val key = row.optString("buildingKey")
        if (key.isBlank()) continue
        out.add(
            HospitalBuildJob(
                buildingKey = key,
                title = hospitalBuildingTitle(key),
                level = row.optInt("level", 0).coerceAtLeast(0),
                endsAt = row.optString("endsAt"),
            ),
        )
    }
    return out
}

fun hospitalBuildingLevels(state: JSONObject): Map<String, Int> {
    val buildings = state.optJSONObject("buildings") ?: JSONObject()
    return hospitalBuildings.associate { spec ->
        spec.key to buildings.optInt(spec.key, 0).coerceAtLeast(0)
    }
}

fun hospitalBuildingViews(
    state: JSONObject,
    catalog: HospitalUpgradeCatalog,
    nowMs: Long = System.currentTimeMillis(),
): List<HospitalBuildingView> {
    val levels = hospitalBuildingLevels(state)
    val stock = hospitalStockOf(state)
    val jobs = hospitalJobsOf(state)
    val busy = jobs.any { job -> !hospitalJobReady(job.endsAt, nowMs) }
    return hospitalBuildings.map { spec ->
        val level = levels[spec.key] ?: 0
        val job = jobs.find { it.buildingKey == spec.key }
        val nextLevel = (level + 1).takeIf { level in 1 until hospitalMaxBuildingLevel }
        val offer = nextLevel?.let { catalog.offer(spec.key, it) }
        val requirements = offer?.requirements.orEmpty().map { (resourceId, amount) ->
            HospitalNeed(resourceId, amount, stock[resourceId] ?: 0)
        }
        val block = hospitalUpgradeBlock(spec.key, nextLevel, levels, requirements, busy, catalog.loaded)
        HospitalBuildingView(
            key = spec.key,
            title = spec.title,
            level = level,
            nextLevel = nextLevel,
            requirements = requirements,
            durationMs = offer?.durationMs ?: 0L,
            upgrading = job != null && !hospitalJobReady(job.endsAt, nowMs),
            endsAt = job?.endsAt.orEmpty(),
            ready = block.isBlank() && nextLevel != null,
            blockReason = block,
        )
    }
}

fun hospitalUpgradeBlock(
    buildingKey: String,
    nextLevel: Int?,
    levels: Map<String, Int>,
    requirements: List<HospitalNeed>,
    busy: Boolean,
    catalogLoaded: Boolean,
): String {
    if (nextLevel == null) return "максимальный уровень"
    if (!catalogLoaded) return "каталог улучшений ещё не прочитан"
    if (busy) return "строитель занят"
    if (buildingKey == "A") {
        val behind = hospitalBuildings.filter { it.key != "A" && (levels[it.key] ?: 0) < nextLevel - 1 }
        if (behind.isNotEmpty()) {
            return "сначала другие комнаты до ${nextLevel - 1} ур."
        }
    } else if ((levels["A"] ?: 0) < nextLevel) {
        return "сначала штаб до $nextLevel ур."
    }
    if (requirements.isEmpty()) return "нет данных об улучшении"
    if (requirements.any { !it.enough }) return "не хватает ресурсов"
    return ""
}

fun hospitalJobReady(endsAt: String, nowMs: Long = System.currentTimeMillis()): Boolean {
    if (endsAt.isBlank()) return false
    val end = try {
        java.time.Instant.parse(endsAt).toEpochMilli()
    } catch (_: Exception) {
        return false
    }
    return nowMs >= end + 2_000L
}

fun hospitalNeedLine(need: HospitalNeed): String =
    "${need.title} ${need.have}/${need.amount}"
