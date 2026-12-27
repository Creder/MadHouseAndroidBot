package madhouse.bot.data

import org.json.JSONObject
import java.io.File

data class DropItem(
    val type: String,
    val name: String,
    val entityId: Int?,
    val zoneId: Int?,
)

data class BossRow(
    val id: Int,
    val name: String,
    val enabled: Boolean,
    val stop: String,
    val approach: String,
    val invite: String,
    val floor: String,
    val floorNumber: Int,
    val blockCode: String,
    val blockName: String,
    val killCount: Int,
    val remaining: List<DropItem>,
    val unlocked: List<DropItem>,
    val rewardExp: Int? = null,
    val rewardGold: Int? = null,
    val rewardPills: Int? = null,
    val rewardUntilLevel: Int? = null,
    val playerLevel: Int? = null,
    val rewardEligible: Boolean? = null,
    val mutagens: List<String> = emptyList(),
    val catalyst: Boolean = false,
)

data class BlockGroup(
    val title: String,
    val bosses: List<BossRow>,
)

data class FloorGroup(
    val title: String,
    val floorNumber: Int,
    val blocks: List<BlockGroup>,
)

data class WorkRow(
    val id: Int,
    val title: String,
    val cycles: Int,
    val floor: String,
    val floorNumber: Int,
    val blockCode: String,
    val blockName: String,
    val enabled: Boolean,
    val stashSetId: Int? = null,
)

data class StashPiece(
    val id: Int,
    val owned: Int,
    val title: String = "",
    /** Ingredient unlocked for drop/purchase (API: purchaseUnlocked). */
    val purchaseUnlocked: Boolean = false,
)

data class StashSet(
    val id: Int,
    val title: String,
    val description: String,
    val kind: String,
    val crafted: Int,
    val sortOrder: Int,
    val pieces: List<StashPiece>,
)

data class BossStashLink(
    val bossName: String,
    val setId: Int,
    val ingredientId: Int,
)

data class StashGroup(
    val title: String,
    val sets: List<StashSet>,
)

data class WorkBlock(
    val title: String,
    val works: List<WorkRow>,
)

data class WorkFloor(
    val title: String,
    val floorNumber: Int,
    val blocks: List<WorkBlock>,
)

data class GearItem(
    val kind: String,
    val id: Int,
    val name: String,
    val level: Int,
    val maxLevel: Int,
    val cost: Int?,
    val equipped: Boolean,
    val picked: Boolean,
) {
    /** Maxed and not worn: nothing left to upgrade */
    val locked: Boolean get() = level >= maxLevel
}

data class GlobalSettings(
    val inviteWaitSeconds: Double = 10.0,
    val acceptFrom: List<String> = emptyList(),
    val acceptFromInvite: Boolean = false,
    val useMedkits: Boolean = true,
    val buyMedkits: Boolean = true,
    val buyQuantity: Int = 100,
    val medkitType: String = "heal_10",
    val medkitCurrency: String = "gold",
    val befriend: Boolean = true,
)

val medkitCurrencyChoices = listOf(
    "gold" to "Золото",
    "pills" to "Пилюли",
)

fun normalizeMedkitCurrency(raw: String?): String =
    if (raw?.trim().equals("pills", ignoreCase = true) == true) "pills" else "gold"

fun medkitCurrencyLabel(raw: String?): String =
    if (normalizeMedkitCurrency(raw) == "pills") "пилюли" else "золото"

data class BattleParticipant(
    val name: String,
    val health: Int?,
    val maxHealth: Int?,
    val damageDealt: Int?,
    val leader: Boolean,
    val playerId: Long? = null,
    val rank: Int? = null,
)

data class BattleSnapshot(
    val bossName: String? = null,
    val bossHealth: Int? = null,
    val bossMaxHealth: Int? = null,
    val elapsedLabel: String? = null,
    val participants: List<BattleParticipant> = emptyList(),
) {
    val active: Boolean get() = !bossName.isNullOrBlank()
}

private val trackedTypes = setOf(
    "clothing_item", "weapon", "room", "pet", "ornament", "stash_ingredient",
)

private val dropKind = mapOf(
    "clothing_item" to "одежда",
    "weapon" to "оружие",
    "room" to "комната",
    "pet" to "питомец",
    "ornament" to "тату",
    "stash_ingredient" to "заначка",
)

val approachLabels = listOf(
    "invites" to "по приглашениям",
    "solo" to "создавать самому",
)

val inviteLabels = listOf(
    "all" to "все друзья",
    "clan" to "соклановцы",
    "none" to "никого",
)

val mutagenTypes = listOf("I", "A", "X", "F", "S", "Z", "W")

val stopLabels = listOf(
    "unique_drops" to "пока не выпадет всё",
    "never" to "бесконечно",
)

fun normalizeStop(raw: String): String = when (raw) {
    "never" -> "never"
    else -> "unique_drops"
}

fun labelOf(options: List<Pair<String, String>>, code: String): String =
    options.firstOrNull { it.first == code }?.second ?: options.first().second

fun dropLabel(item: DropItem, peers: List<DropItem>): String {
    val kind = dropKind[item.type] ?: item.type.ifBlank { "предмет" }
    val text = "$kind ${item.name}"
    if (item.type == "ornament" && item.zoneId != null) {
        return "$text, зона ${item.zoneId}"
    }
    val same = peers.count { it.type == item.type && it.name == item.name }
    return if (same > 1 && item.entityId != null) "$text #${item.entityId}" else text
}

fun remainingLine(boss: BossRow): String {
    if (boss.remaining.isNotEmpty()) {
        return boss.remaining.joinToString(", ") { dropLabel(it, boss.remaining) }
    }
    return if (boss.unlocked.isNotEmpty()) "всё выбито" else "уникального дропа нет"
}

fun BossRow.uniqueDropTotal(): Int = remaining.size + unlocked.size

fun BossRow.allUniqueDropsCollected(): Boolean =
    uniqueDropTotal() > 0 && remaining.isEmpty()

fun BossRow.uniqueDropCountLine(): String = when {
    allUniqueDropsCollected() -> "лут: всё выбито"
    uniqueDropTotal() == 0 -> "уникального лута нет"
    else -> "лут: осталось ${remaining.size} из ${uniqueDropTotal()}"
}

fun BossRow.catalystLines(): List<String> {
    val lines = mutagens.map { it.replace("Мутаген", "Катализатор") }.toMutableList()
    if (catalyst && lines.isEmpty()) lines.add("катализатор")
    return lines
}

fun killsLine(count: Int): String {
    val mod100 = count % 100
    val mod10 = count % 10
    val word = when {
        mod100 in 11..14 -> "раз"
        mod10 == 1 -> "раз"
        mod10 in 2..4 -> "раза"
        else -> "раз"
    }
    return "убит $count $word"
}

fun sessionKillsLine(count: Int): String = "за сессию: $count"

private const val BOSSES_PER_BLOCK = 2

/** Same map as rf_bot.constants.FLOOR_BOSSES. Records saved before a floor was scanned have no floor. */
private val floorBosses: List<Pair<String, IntRange>> = listOf(
    "A" to (1..6),
    "B" to (7..12),
    "C" to (13..18),
    "D" to (19..24),
    "E" to (25..30),
    "F" to (31..36),
    "G" to (37..42),
    "H" to (43..48),
    "I" to (49..54),
    "J" to (55..60),
    "K" to (61..66),
    "L" to (67..72),
    "M" to (73..78),
    "N" to (79..86),
    "O" to (87..92),
    "$" to (93..108),
)

data class BossPlace(val floor: String, val floorNumber: Int, val blockCode: String)

fun bossPlace(id: Int): BossPlace? {
    for ((number, entry) in floorBosses.withIndex()) {
        val (code, ids) = entry
        val index = id - ids.first
        if (id !in ids) continue
        val block = index / BOSSES_PER_BLOCK + 1
        return BossPlace(code, number + 1, "$code$block")
    }
    return null
}

/** Saved location wins. A blank floor falls back to the map, including N, O and $. */
fun locatedBoss(id: Int, floor: String, floorNumber: Int, blockCode: String): BossPlace {
    val slot = bossPlace(id)
    return BossPlace(
        floor = floor.ifBlank { slot?.floor.orEmpty() },
        floorNumber = if (floorNumber != 10_000) floorNumber else slot?.floorNumber ?: 10_000,
        blockCode = blockCode.ifBlank { slot?.blockCode.orEmpty() },
    )
}

fun groupBosses(rows: List<BossRow>): List<FloorGroup> {
    val floors = linkedMapOf<Pair<Int, String>, LinkedHashMap<Triple<Int, String, String>, MutableList<BossRow>>>()
    for (row in rows) {
        val floorKey = row.floorNumber to row.floor
        val blockKey = Triple(blockNumber(row.blockCode), row.blockCode, row.blockName)
        floors.getOrPut(floorKey) { linkedMapOf() }
            .getOrPut(blockKey) { mutableListOf() }
            .add(row)
    }
    return floors.entries
        .sortedBy { it.key.first }
        .map { (floorKey, blocks) ->
            val title = if (floorKey.second.isNotBlank()) "Этаж ${floorKey.second}" else "Без этажа"
            FloorGroup(
                title = title,
                floorNumber = floorKey.first,
                blocks = blocks.entries
                    .sortedBy { it.key.first }
                    .map { (key, bosses) ->
                        BlockGroup(
                            title = blockTitle(key.second, key.third),
                            bosses = bosses.sortedBy { it.id },
                        )
                    },
            )
        }
}

fun groupWorks(rows: List<WorkRow>): List<WorkFloor> {
    val floors = linkedMapOf<Pair<Int, String>, LinkedHashMap<Triple<Int, String, String>, MutableList<WorkRow>>>()
    for (row in rows) {
        val floorKey = row.floorNumber to row.floor
        val blockKey = Triple(blockNumber(row.blockCode), row.blockCode, row.blockName)
        floors.getOrPut(floorKey) { linkedMapOf() }
            .getOrPut(blockKey) { mutableListOf() }
            .add(row)
    }
    return floors.entries
        .sortedBy { it.key.first }
        .map { (floorKey, blocks) ->
            val title = if (floorKey.second.isNotBlank()) "Этаж ${floorKey.second}" else "Без этажа"
            WorkFloor(
                title = title,
                floorNumber = floorKey.first,
                blocks = blocks.entries
                    .sortedBy { it.key.first }
                    .map { (key, works) ->
                        WorkBlock(
                            title = blockTitle(key.second, key.third),
                            works = works.sortedBy { it.id },
                        )
                    },
            )
        }
}

private fun blockNumber(code: String): Int {
    val digits = code.takeLastWhile { it.isDigit() }
    return digits.toIntOrNull() ?: 0
}

private fun blockTitle(code: String, name: String): String = when {
    code.isNotBlank() && name.isNotBlank() -> "$code · $name"
    code.isNotBlank() -> code
    name.isNotBlank() -> name
    else -> "Блок"
}

fun isTrackedDrop(type: String): Boolean = type in trackedTypes

/** purchaseUnlocked по (setId, ingredientId) из stash.json. */
fun stashPieceUnlocks(dir: File?): Map<Pair<Int, Int>, Boolean> {
    if (dir == null) return emptyMap()
    val file = File(dir, "stash.json")
    if (!file.isFile) return emptyMap()
    val root = try {
        JSONObject(file.readText())
    } catch (_: Exception) {
        return emptyMap()
    }
    val sets = root.optJSONArray("sets") ?: return emptyMap()
    val out = mutableMapOf<Pair<Int, Int>, Boolean>()
    for (index in 0 until sets.length()) {
        val set = sets.optJSONObject(index) ?: continue
        val setId = set.optInt("id")
        if (setId <= 0) continue
        val pieces = set.optJSONArray("pieces") ?: continue
        for (pieceIndex in 0 until pieces.length()) {
            val piece = pieces.optJSONObject(pieceIndex) ?: continue
            val ingredientId = piece.optInt("id")
            if (ingredientId <= 0) continue
            val opened = piece.has("purchaseUnlocked") && piece.optBoolean("purchaseUnlocked")
            out[setId to ingredientId] = opened
        }
    }
    return out
}

/** Детали заначек, которые в stash.json уже открыты (purchaseUnlocked). */
fun unlockedStashPieces(dir: File): Set<Pair<Int, Int>> =
    stashPieceUnlocks(dir).filterValues { it }.keys

fun groupStash(sets: List<StashSet>): List<StashGroup> {
    val groups = linkedMapOf<String, MutableList<StashSet>>()
    for (set in sets.sortedBy { it.sortOrder }) {
        groups.getOrPut(stashGroupTitle(set)) { mutableListOf() }.add(set)
    }
    return groups.map { (title, rows) -> StashGroup(title, rows) }
}

fun stashGroupTitle(set: StashSet): String {
    val desc = set.description.trim()
    if (desc.startsWith("Этаж:")) {
        val floor = desc.removePrefix("Этаж:").trim()
        return if (floor.isEmpty()) "Этаж" else "Этаж $floor"
    }
    if (set.kind == "composite") return "Составные"
    if (desc.equals("Составная серия", ignoreCase = true)) return "С боссов"
    return desc.ifBlank { "Прочие" }
}

fun stashSource(set: StashSet, works: List<WorkRow>, links: List<BossStashLink>): String {
    val work = works.firstOrNull { it.stashSetId == set.id }
        ?: works.firstOrNull { it.id == set.id && it.stashSetId == null }
    val bosses = links.filter { it.setId == set.id }.map { it.bossName }.filter { it.isNotBlank() }.distinct()
    val lines = mutableListOf<String>()
    if (work != null) {
        val block = listOf(work.blockCode, work.blockName).filter { it.isNotBlank() }.joinToString(" · ")
        val place = listOf(work.title, block).filter { it.isNotBlank() }.joinToString(" · ")
        if (place.isNotBlank()) lines.add(place)
    }
    if (bosses.isNotEmpty()) {
        lines.add(if (bosses.size == 1) "босс ${bosses.first()}" else "боссы ${bosses.joinToString(", ")}")
    }
    if (lines.isNotEmpty()) return lines.joinToString("\n")
    val desc = set.description.trim()
    if (desc.startsWith("Этаж:")) {
        return "этаж ${desc.removePrefix("Этаж:").trim()}, локация появится после скана работенки"
    }
    if (desc.equals("Составная серия", ignoreCase = true)) return "босс появится после скана боссов"
    if (set.kind == "composite") return "собирается из других наборов"
    return desc.ifBlank { "источник появится после скана" }
}

fun stashSummary(set: StashSet): String {
    val owned = set.pieces.sumOf { it.owned }
    val noun = if (set.kind == "composite") "наборов" else "деталей"
    return "$noun $owned · ${craftedLabel(set.crafted)}"
}

fun stashPiecesLine(set: StashSet, links: List<BossStashLink>): String {
    if (set.pieces.isEmpty()) return ""
    val bosses = links.filter { it.setId == set.id }.groupBy { it.ingredientId }
    return set.pieces.joinToString(" · ") { piece ->
        val names = bosses[piece.id].orEmpty().map { it.bossName }.filter { it.isNotBlank() }.distinct()
        val mark = if (names.isEmpty()) "" else " (${names.joinToString(", ")})"
        val title = shortStashName(piece.title)
        if (title.isBlank()) "${piece.owned}$mark" else "$title ${piece.owned}$mark"
    }
}

private fun craftedLabel(count: Int): String {
    val mod100 = count % 100
    val mod10 = count % 10
    val word = when {
        mod100 in 11..14 -> "раз"
        mod10 == 1 -> "раз"
        mod10 in 2..4 -> "раза"
        else -> "раз"
    }
    return "собрано $count $word"
}

private fun shortStashName(title: String): String =
    title.removePrefix("Набор ").trim().removeSurrounding("«", "»").trim()
