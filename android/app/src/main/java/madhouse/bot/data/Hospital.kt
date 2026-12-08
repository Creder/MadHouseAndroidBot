package madhouse.bot.data

import org.json.JSONObject
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.math.abs

data class HospitalProductSpec(
    val id: String,
    val title: String,
    val buildingKey: String,
    val alias: String = "",
    val sortie: Boolean = false,
)

val hospitalCraftProducts = listOf(
    HospitalProductSpec("scalpel", "Скальпель", "WS", sortie = true),
    HospitalProductSpec("syringe", "Аминазин", "WR", alias = "шприц с ядом", sortie = true),
    HospitalProductSpec("shock", "Электрошок", "PW", alias = "шокер", sortie = true),
    HospitalProductSpec("zelenka", "Зелёнка", "NR"),
    HospitalProductSpec("bandage", "Бинт", "NR"),
    HospitalProductSpec("drip", "Капельница", "NR"),
)

val hospitalSortieProducts = hospitalCraftProducts.filter { it.sortie }

data class HospitalDuration(
    val minutes: Int,
    val gateLevel: Int,
) {
    val ms: Long = minutes * 60_000L
}

/** Минуты вылазки и уровень ворот, с которого срок открыт. Как в клиенте игры. */
val hospitalSortieDurations = listOf(
    HospitalDuration(30, 1),
    HospitalDuration(60, 1),
    HospitalDuration(120, 2),
    HospitalDuration(240, 4),
    HospitalDuration(480, 7),
    HospitalDuration(720, 10),
)

/** Уровень ворот, с которого открыта бригада 0, 1 и 2. */
val hospitalCrewUnlockLevels = listOf(1, 3, 6)

fun hospitalTitle(id: String): String =
    hospitalCraftProducts.find { it.id == id }?.title ?: id

data class HospitalCraftPick(
    val enabled: Boolean = false,
    val amount: Int = 0,
    val resources: Boolean = false,
)

data class HospitalCrewPick(
    val enabled: Boolean = false,
    val productId: String = "scalpel",
    val durationMs: Long = 0,
)

data class HospitalCraftSettings(
    val picks: Map<String, HospitalCraftPick> = emptyMap(),
    val crews: Map<Int, HospitalCrewPick> = emptyMap(),
) {
    fun pick(id: String): HospitalCraftPick = picks[id] ?: HospitalCraftPick()

    fun with(id: String, next: HospitalCraftPick): HospitalCraftSettings =
        copy(picks = picks + (id to next))

    fun crew(index: Int): HospitalCrewPick = crews[index] ?: HospitalCrewPick()

    fun withCrew(index: Int, next: HospitalCrewPick): HospitalCraftSettings =
        copy(crews = crews + (index to next))

    fun anyEnabled(): Boolean {
        if (hospitalCraftProducts.any { spec ->
                val row = pick(spec.id)
                row.enabled || row.resources
            }
        ) {
            return true
        }
        return crews.any { it.value.enabled }
    }
}

data class HospitalBatchOffer(
    val amount: Int,
    val seconds: Int,
)

data class HospitalOrderView(
    val productId: String,
    val amount: Int,
    val made: Int,
    val ready: Boolean,
    val endsAt: String,
)

data class HospitalProductView(
    val id: String,
    val title: String,
    val buildingKey: String,
    val roomLevel: Int,
    val count: Int,
    val unlocked: Boolean,
    val unlockLevel: Int,
    val craftSeconds: Int,
    val batchMax: Int,
    val packs: List<HospitalBatchOffer>,
    val ingredientHave: Int,
    val order: HospitalOrderView?,
    val upgradingTo: Int?,
    val upgradeEndsAt: String,
)

data class HospitalCrewView(
    val index: Int,
    val unlockLevel: Int,
    val unlocked: Boolean,
    val state: String,
    val productId: String,
    val amount: Int,
    val durationMs: Long,
    val endsAt: String,
    val postCut: Double,
    val fighters: List<String>,
)

data class HospitalGateView(
    val level: Int = 0,
    val totalCut: Double = 0.0,
    val crews: List<HospitalCrewView> = emptyList(),
)

data class HospitalSnapshot(
    val loaded: Boolean = false,
    val serverTime: String = "",
    val products: List<HospitalProductView> = emptyList(),
    val gate: HospitalGateView = HospitalGateView(),
)

fun formatHospitalDuration(totalSeconds: Int): String {
    val seconds = totalSeconds.coerceAtLeast(0)
    val hours = seconds / 3600
    val minutes = (seconds % 3600) / 60
    val rest = seconds % 60
    return buildString {
        if (hours > 0) append("$hours ч")
        if (minutes > 0) {
            if (isNotEmpty()) append(' ')
            append("$minutes мин")
        }
        if (rest > 0 && hours == 0) {
            if (isNotEmpty()) append(' ')
            append("$rest с")
        }
        if (isEmpty()) append("0 с")
    }
}

fun formatHospitalClock(iso: String): String {
    if (iso.isBlank()) return ""
    return try {
        Instant.parse(iso)
            .atZone(ZoneId.systemDefault())
            .format(DateTimeFormatter.ofPattern("HH:mm"))
    } catch (_: Exception) {
        ""
    }
}

fun hospitalPackLabel(offer: HospitalBatchOffer): String =
    "${offer.amount} шт · ${formatHospitalDuration(offer.seconds)}"

fun hospitalDurationLabel(duration: HospitalDuration): String =
    formatHospitalDuration(duration.minutes * 60)

fun unlockedSortieDurations(gateLevel: Int): List<HospitalDuration> =
    hospitalSortieDurations.filter { gateLevel >= it.gateLevel }

fun resolveSortieDuration(savedMs: Long, gateLevel: Int): Long {
    val open = unlockedSortieDurations(gateLevel)
    if (open.isEmpty()) return 0
    if (open.any { it.ms == savedMs }) return savedMs
    return open.maxOf { it.ms }
}

fun resolveSortieProduct(saved: String): String {
    val ids = hospitalSortieProducts.map { it.id }
    return if (saved in ids) saved else ids.first()
}

fun formatHospitalCut(value: Double): String {
    val points = (value * 100).let { kotlin.math.round(it).toInt() }
    return "$points%"
}

fun resolveHospitalAmount(saved: Int, packs: List<Int>): Int {
    if (packs.isEmpty()) return 0
    if (saved in packs) return saved
    if (saved <= 0) return packs.max()
    return packs.minBy { abs(it - saved) }
}

fun hospitalOrderReady(order: HospitalOrderView, nowMs: Long = System.currentTimeMillis()): Boolean {
    if (order.ready) return true
    val end = try {
        Instant.parse(order.endsAt).toEpochMilli()
    } catch (_: Exception) {
        return false
    }
    return nowMs >= end + 2_000L
}

fun hospitalStateOf(payload: JSONObject): JSONObject = payload.optJSONObject("state") ?: payload

fun parseHospitalSnapshot(payload: JSONObject): HospitalSnapshot {
    val state = hospitalStateOf(payload)
    val buildings = state.optJSONObject("buildings") ?: JSONObject()
    val jobs = indexByKey(state.optJSONArray("jobs"), "buildingKey")
    val orders = state.optJSONArray("orders")
    val byProduct = mutableMapOf<String, JSONObject>()
    val products = state.optJSONArray("products")
    if (products != null) {
        for (index in 0 until products.length()) {
            val row = products.optJSONObject(index) ?: continue
            val id = row.optString("id")
            if (id.isNotBlank()) byProduct[id] = row
        }
    }
    val views = hospitalCraftProducts.mapNotNull { spec ->
        val row = byProduct[spec.id] ?: return@mapNotNull null
        val craftSeconds = row.optInt("craftSeconds", 0).coerceAtLeast(0)
        val batchMax = row.optInt("batchMax", 0).coerceAtLeast(0)
        val buildingKey = row.optString("buildingKey").ifBlank { spec.buildingKey }
        val job = jobs[buildingKey]
        HospitalProductView(
            id = spec.id,
            title = spec.title,
            buildingKey = buildingKey,
            roomLevel = buildings.optInt(buildingKey, 0),
            count = row.optInt("count", 0).coerceAtLeast(0),
            unlocked = row.optBoolean("isUnlocked", false),
            unlockLevel = row.optInt("unlockLevel", 1).coerceAtLeast(1),
            craftSeconds = craftSeconds,
            batchMax = batchMax,
            packs = timePacks(row, craftSeconds, batchMax),
            ingredientHave = row.optInt("ingredientHave", 0).coerceAtLeast(0),
            order = orderFor(orders, spec.id, spec.buildingKey),
            upgradingTo = job?.optInt("level", 0)?.takeIf { it > 0 },
            upgradeEndsAt = job?.optString("endsAt").orEmpty(),
        )
    }
    return HospitalSnapshot(
        loaded = true,
        serverTime = state.optString("serverTime"),
        products = views,
        gate = parseGate(state.optJSONObject("gate"), state.optString("serverTime")),
    )
}

private fun parseGate(gate: JSONObject?, serverTime: String): HospitalGateView {
    val level = gate?.optInt("level", 0)?.coerceAtLeast(0) ?: 0
    val now = hospitalInstant(serverTime) ?: System.currentTimeMillis()
    val byIndex = mutableMapOf<Int, JSONObject>()
    val crews = gate?.optJSONArray("crews")
    if (crews != null) {
        for (index in 0 until crews.length()) {
            val row = crews.optJSONObject(index) ?: continue
            byIndex[row.optInt("crew", index)] = row
        }
    }
    val views = hospitalCrewUnlockLevels.mapIndexed { index, unlockLevel ->
        val row = byIndex[index]
        val unlocked = row != null || level >= unlockLevel
        val endsAt = row?.optString("endsAt").orEmpty()
        val raw = row?.optString("state").orEmpty()
        val stateName = when {
            !unlocked -> "locked"
            raw == "out" && hospitalReturned(endsAt, now) -> "back"
            raw.isBlank() -> "post"
            else -> raw
        }
        HospitalCrewView(
            index = index,
            unlockLevel = unlockLevel,
            unlocked = unlocked,
            state = stateName,
            productId = row?.optString("productId").orEmpty(),
            amount = row?.optInt("amount", 0)?.coerceAtLeast(0) ?: 0,
            durationMs = row?.optLong("durationMs", 0L)?.coerceAtLeast(0L) ?: 0L,
            endsAt = endsAt,
            postCut = row?.optDouble("postCut", 0.0) ?: 0.0,
            fighters = fighterNames(row?.optJSONArray("fighters")),
        )
    }
    return HospitalGateView(
        level = level,
        totalCut = gate?.optDouble("totalCut", 0.0) ?: 0.0,
        crews = views,
    )
}

private fun fighterNames(array: org.json.JSONArray?): List<String> {
    if (array == null) return emptyList()
    return (0 until array.length()).mapNotNull { index ->
        array.optJSONObject(index)?.optString("name")?.takeIf { it.isNotBlank() }
    }
}

private fun hospitalInstant(iso: String): Long? {
    if (iso.isBlank()) return null
    return try {
        Instant.parse(iso).toEpochMilli()
    } catch (_: Exception) {
        null
    }
}

private fun hospitalReturned(endsAt: String, nowMs: Long): Boolean {
    val end = hospitalInstant(endsAt) ?: return false
    return nowMs >= end + 2_000L
}

private fun timePacks(row: JSONObject, craftSeconds: Int, batchMax: Int): List<HospitalBatchOffer> {
    if (batchMax <= 0) return emptyList()
    val amounts = linkedSetOf<Int>()
    val offers = row.optJSONArray("buyOffers")
    if (offers != null) {
        for (index in 0 until offers.length()) {
            val amount = offers.optJSONObject(index)?.optInt("amount", 0) ?: 0
            if (amount in 1..batchMax) amounts.add(amount)
        }
    }
    if (amounts.isEmpty()) amounts.add(batchMax)
    return amounts.sorted().map { amount ->
        HospitalBatchOffer(amount = amount, seconds = amount * craftSeconds)
    }
}

private fun orderFor(orders: org.json.JSONArray?, productId: String, buildingKey: String): HospitalOrderView? {
    if (orders == null) return null
    var onBuilding: JSONObject? = null
    for (index in 0 until orders.length()) {
        val row = orders.optJSONObject(index) ?: continue
        if (row.optString("productId") == productId) return row.toOrder()
        if (onBuilding == null && row.optString("buildingKey") == buildingKey) onBuilding = row
    }
    return onBuilding?.toOrder()
}

private fun JSONObject.toOrder(): HospitalOrderView = HospitalOrderView(
    productId = optString("productId"),
    amount = optInt("amount", 0).coerceAtLeast(0),
    made = optInt("made", 0).coerceAtLeast(0),
    ready = optBoolean("isReady", false),
    endsAt = optString("endsAt"),
)

private fun indexByKey(array: org.json.JSONArray?, key: String): Map<String, JSONObject> {
    if (array == null) return emptyMap()
    val out = linkedMapOf<String, JSONObject>()
    for (index in 0 until array.length()) {
        val row = array.optJSONObject(index) ?: continue
        val id = row.optString(key)
        if (id.isNotBlank()) out[id] = row
    }
    return out
}
