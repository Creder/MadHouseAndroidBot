package madhouse.bot.data

import org.json.JSONArray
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

data class HospitalBossPick(
    val enabled: Boolean = false,
    val approach: String = "invites",
    val invite: String = "none",
    val stop: String = "unique_drops",
)

data class HospitalFightSettings(
    val damagePercent: Int = 3,
    val boostShock: Boolean = false,
    val boostMedicine: Boolean = false,
    val bosses: Map<Int, HospitalBossPick> = emptyMap(),
) {
    fun boss(id: Int): HospitalBossPick = bosses[id] ?: HospitalBossPick()

    fun withBoss(id: Int, next: HospitalBossPick): HospitalFightSettings =
        copy(bosses = bosses + (id to next))
}

fun normalizeHospitalDamage(raw: Int): Int = if (raw >= 10) 10 else 3

data class HospitalCraftSettings(
    val picks: Map<String, HospitalCraftPick> = emptyMap(),
    val crews: Map<Int, HospitalCrewPick> = emptyMap(),
    val fights: HospitalFightSettings = HospitalFightSettings(),
) {
    fun pick(id: String): HospitalCraftPick = picks[id] ?: HospitalCraftPick()

    fun with(id: String, next: HospitalCraftPick): HospitalCraftSettings =
        copy(picks = picks + (id to next))

    fun crew(index: Int): HospitalCrewPick = crews[index] ?: HospitalCrewPick()

    fun withCrew(index: Int, next: HospitalCrewPick): HospitalCraftSettings =
        copy(crews = crews + (index to next))

    fun withFights(next: HospitalFightSettings): HospitalCraftSettings = copy(fights = next)

    fun withBoss(id: Int, next: HospitalBossPick): HospitalCraftSettings =
        copy(fights = fights.withBoss(id, next))

    fun anyEnabled(): Boolean {
        if (hospitalCraftProducts.any { spec ->
                val row = pick(spec.id)
                row.enabled || row.resources
            }
        ) {
            return true
        }
        if (crews.any { it.value.enabled }) return true
        return fights.bosses.any { it.value.enabled }
    }

    fun supplyEnabled(): Boolean {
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
    val damage: Int = 0,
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
    val buildings: List<HospitalBuildingView> = emptyList(),
    val job: HospitalBuildJob? = null,
    val builders: Int = 1,
    val catalogVersion: String = "",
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
            damage = row.optInt("damage", 0).coerceAtLeast(0),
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
    val buildJobs = hospitalJobsOf(state)
    return HospitalSnapshot(
        loaded = true,
        serverTime = state.optString("serverTime"),
        products = views,
        gate = parseGate(state.optJSONObject("gate"), state.optString("serverTime")),
        buildings = hospitalBuildingViews(state, HospitalUpgradeCatalog()),
        job = buildJobs.firstOrNull { !hospitalJobReady(it.endsAt) } ?: buildJobs.firstOrNull(),
        builders = state.optInt("builders", 1).coerceAtLeast(1),
        catalogVersion = state.opt("catalogVersion")?.toString()?.trim().orEmpty(),
    )
}

fun HospitalSnapshot.withCatalog(catalog: HospitalUpgradeCatalog, state: JSONObject): HospitalSnapshot {
    if (!loaded) return this
    return copy(buildings = hospitalBuildingViews(state, catalog))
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

fun HospitalSnapshot.productCount(id: String): Int =
    products.find { it.id == id }?.count ?: 0

fun HospitalSnapshot.weaponStock(): Int =
    productCount("scalpel") + productCount("syringe") + productCount("shock")

data class HospitalUniqueDrop(
    val kind: String,
    val name: String,
    val owned: Boolean,
)

data class HospitalBossView(
    val id: Int,
    val name: String,
    val floor: Int,
    val floorTitle: String,
    val health: Int,
    val fightSeconds: Int,
    val wins: Int,
    val isOpen: Boolean,
    val uniques: List<HospitalUniqueDrop>,
    val lootLines: List<String>,
) {
    val remaining: List<HospitalUniqueDrop> get() = uniques.filter { !it.owned }
    val unlocked: List<HospitalUniqueDrop> get() = uniques.filter { it.owned }

    fun allUniqueCollected(): Boolean = uniques.isNotEmpty() && remaining.isEmpty()

    fun uniqueCountLine(): String = when {
        allUniqueCollected() -> "лут: всё выбито"
        uniques.isEmpty() -> "уникального лута нет"
        else -> "лут: осталось ${remaining.size} из ${uniques.size}"
    }
}

data class HospitalFloorGroup(
    val floor: Int,
    val title: String,
    val isOpen: Boolean,
    val bosses: List<HospitalBossView>,
)

data class HospitalBossCatalog(
    val loaded: Boolean = false,
    val openFloor: Int = 0,
    val floors: List<HospitalFloorGroup> = emptyList(),
)

fun hospitalUniqueLabel(item: HospitalUniqueDrop): String = when (item.kind) {
    "clothing" -> "одежда ${item.name}"
    "ornament" -> "тату ${item.name}"
    else -> item.name.ifBlank { "трофей" }
}

data class HospitalDropFlags(
    val clothing: Set<Int> = emptySet(),
    val ornaments: Set<Int> = emptySet(),
    val loaded: Boolean = false,
)

fun clothingPieceDropped(item: JSONObject): Boolean {
    if (item.optBoolean("unlockedByBoss")) return true
    if (item.optJSONObject("playerState")?.optBoolean("unlockedByBoss") == true) return true
    return item.optBoolean("unlocked")
}

fun ornamentPieceDropped(item: JSONObject): Boolean {
    if (item.optBoolean("unlockedByBoss") || item.optBoolean("received")) return true
    if (item.optJSONObject("playerState")?.optBoolean("unlockedByBoss") == true) return true
    if (!item.has("unlocked")) return false
    return item.optBoolean("unlocked")
}

fun parseHospitalBossCatalog(
    payloads: List<JSONObject>,
    drops: HospitalDropFlags = HospitalDropFlags(),
): HospitalBossCatalog {
    if (payloads.isEmpty()) return HospitalBossCatalog()
    val open = payloads.first().optInt("openFloor", 1).coerceAtLeast(1)
    val floors = payloads.mapNotNull { payload ->
        val floor = payload.optJSONArray("floors")?.optJSONObject(0) ?: return@mapNotNull null
        val rows = floor.optJSONArray("bosses") ?: return@mapNotNull null
        val number = floor.optInt("floor")
        val title = floor.optString("title").ifBlank { "Этаж $number" }
        HospitalFloorGroup(
            floor = number,
            title = title,
            isOpen = floor.optBoolean("isOpen", false),
            bosses = (0 until rows.length()).mapNotNull { index ->
                rows.optJSONObject(index)?.let { parseHospitalBoss(it, title, drops) }
            },
        )
    }
    return HospitalBossCatalog(loaded = floors.isNotEmpty(), openFloor = open, floors = floors)
}

private fun parseHospitalBoss(row: JSONObject, floorTitle: String, drops: HospitalDropFlags): HospitalBossView {
    val uniques = mutableListOf<HospitalUniqueDrop>()
    val sets = row.optJSONArray("clothingUnlocks")
    if (sets != null) {
        for (index in 0 until sets.length()) {
            val set = sets.optJSONObject(index) ?: continue
            val setName = set.optString("name")
            val pieces = set.optJSONArray("pieces") ?: continue
            for (pieceIndex in 0 until pieces.length()) {
                val piece = pieces.optJSONObject(pieceIndex) ?: continue
                val slot = piece.optString("name").ifBlank { "кусок" }
                val itemId = piece.optInt("itemId", 0)
                val dropped = if (drops.loaded && itemId > 0) itemId in drops.clothing else false
                uniques.add(
                    HospitalUniqueDrop(
                        kind = "clothing",
                        name = if (setName.isBlank()) slot else "$setName · $slot",
                        owned = dropped,
                    ),
                )
            }
        }
    }
    val wardrobe = row.optJSONObject("wardrobe")
    if (wardrobe != null) {
        val setName = wardrobe.optString("name").ifBlank { "тату" }
        val pieces = wardrobe.optJSONArray("pieces")
        if (pieces != null) {
            for (index in 0 until pieces.length()) {
                val piece = pieces.optJSONObject(index) ?: continue
                val zone = piece.optInt("zoneId", 0)
                val elementId = piece.optInt("elementId", 0)
                val dropped = if (drops.loaded && elementId > 0) elementId in drops.ornaments else false
                uniques.add(
                    HospitalUniqueDrop(
                        kind = "ornament",
                        name = if (zone > 0) "$setName · зона $zone" else setName,
                        owned = dropped,
                    ),
                )
            }
        }
    }
    if (row.optInt("trophyId", 0) > 0) {
        uniques.add(
            HospitalUniqueDrop(
                kind = "trophy",
                name = "трофей",
                owned = row.optBoolean("trophyOwned", false),
            ),
        )
    }
    return HospitalBossView(
        id = row.optInt("id"),
        name = row.optString("name").ifBlank { "Босс ${row.optInt("id")}" },
        floor = row.optInt("floor"),
        floorTitle = floorTitle,
        health = row.optInt("health", 0).coerceAtLeast(0),
        fightSeconds = row.optInt("fightSeconds", 0).coerceAtLeast(0),
        wins = row.optInt("wins", 0).coerceAtLeast(0),
        isOpen = row.optBoolean("isOpen", false),
        uniques = uniques,
        lootLines = lootLines(row.optJSONArray("loot")),
    )
}

private fun lootLines(loot: JSONArray?): List<String> {
    if (loot == null) return emptyList()
    val lines = mutableListOf<String>()
    for (groupIndex in 0 until loot.length()) {
        val items = loot.optJSONObject(groupIndex)?.optJSONArray("items") ?: continue
        for (index in 0 until items.length()) {
            val item = items.optJSONObject(index) ?: continue
            val id = item.optInt("resourceId", 0)
            val amount = item.optJSONObject("amount")
            val min = amount?.optInt("min", 0) ?: 0
            val max = amount?.optInt("max", min) ?: min
            val span = if (max <= 0) "" else if (min == max) " · $min" else " · $min–$max"
            val title = hospitalLootName(item.cleanText("productId"), id)
            lines.add("$title$span")
        }
    }
    return lines
}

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
