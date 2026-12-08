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
)

val hospitalCraftProducts = listOf(
    HospitalProductSpec("scalpel", "Скальпель", "WS"),
    HospitalProductSpec("syringe", "Аминазин", "WR", alias = "шприц с ядом"),
    HospitalProductSpec("shock", "Электрошок", "PW", alias = "шокер"),
    HospitalProductSpec("zelenka", "Зелёнка", "NR"),
    HospitalProductSpec("bandage", "Бинт", "NR"),
    HospitalProductSpec("drip", "Капельница", "NR"),
)

fun hospitalTitle(id: String): String =
    hospitalCraftProducts.find { it.id == id }?.title ?: id

data class HospitalCraftPick(
    val enabled: Boolean = false,
    val amount: Int = 0,
    val resources: Boolean = false,
)

data class HospitalCraftSettings(
    val picks: Map<String, HospitalCraftPick> = emptyMap(),
) {
    fun pick(id: String): HospitalCraftPick = picks[id] ?: HospitalCraftPick()

    fun with(id: String, next: HospitalCraftPick): HospitalCraftSettings =
        copy(picks = picks + (id to next))

    fun anyEnabled(): Boolean =
        hospitalCraftProducts.any { spec ->
            val row = pick(spec.id)
            row.enabled || row.resources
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

data class HospitalSnapshot(
    val loaded: Boolean = false,
    val serverTime: String = "",
    val products: List<HospitalProductView> = emptyList(),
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
    )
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
