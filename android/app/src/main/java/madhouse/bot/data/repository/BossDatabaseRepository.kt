package madhouse.bot.data.repository

import madhouse.bot.data.BossRow
import madhouse.bot.data.BossStashLink
import madhouse.bot.data.DropItem
import madhouse.bot.data.approachLabels
import madhouse.bot.data.isTrackedDrop
import madhouse.bot.data.locatedBoss
import madhouse.bot.data.normalizeStop
import madhouse.bot.data.stashPieceUnlocks
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

class BossDatabaseRepository(filesDir: File) {
    val file: File = File(filesDir, "boss_drops.json")

    fun read() = LocalJson.read(file)

    fun ensureBootstrap() {
        if (!file.isFile) {
            madhouse.bot.data.JsonFiles.writeAtomic(file, """{"bosses":[]}""")
        }
    }

    fun merge(db: JSONObject?, config: JSONObject?): List<BossRow> {
        val configured = readConfigured(config)
        val byName = linkedMapOf<String, BossRow>()
        val rows = mutableListOf<BossRow>()
        val bosses = db?.optJSONArray("bosses")
        val stashState = stashPieceUnlocks(file.parentFile)
        if (bosses != null) {
            for (index in 0 until bosses.length()) {
                val item = bosses.optJSONObject(index) ?: continue
                val id = item.optInt("id", -1)
                if (id <= 0) continue
                val name = item.optString("name").ifBlank { id.toString() }
                val place = locatedBoss(
                    id,
                    item.optString("floor"),
                    if (item.has("floorNumber") && !item.isNull("floorNumber")) {
                        item.optInt("floorNumber", 10_000)
                    } else {
                        10_000
                    },
                    item.optString("blockCode"),
                )
                val row = applyProgress(
                    BossRow(
                        id = id,
                        name = name,
                        enabled = false,
                        stop = "never",
                        approach = "invites",
                        invite = "none",
                        floor = place.floor,
                        floorNumber = place.floorNumber,
                        blockCode = place.blockCode,
                        blockName = item.optString("blockName"),
                        killCount = 0,
                        remaining = emptyList(),
                        unlocked = emptyList(),
                    ),
                    item,
                    stashState,
                )
                rows.add(row)
                byName.putIfAbsent(normalize(name), row)
                val english = item.optString("nameEn")
                if (english.isNotBlank()) byName.putIfAbsent(normalize(english), row)
            }
        }
        val enabledIds = mutableListOf<Int>()
        for ((name, stop, approach, invite) in configured) {
            val row = byName[normalize(name)]
            if (row == null) {
                if (rows.none { normalize(it.name) == normalize(name) }) {
                    rows.add(
                        BossRow(
                            id = -rows.size - 1,
                            name = name,
                            enabled = true,
                            stop = stop,
                            approach = approach,
                            invite = invite,
                            floor = "",
                            floorNumber = 10_000,
                            blockCode = "",
                            blockName = "",
                            killCount = 0,
                            remaining = emptyList(),
                            unlocked = emptyList(),
                        ),
                    )
                }
                continue
            }
            if (row.id in enabledIds) continue
            val updated = row.copy(enabled = true, stop = stop, approach = approach, invite = invite)
            val at = rows.indexOfFirst { it.id == row.id }
            if (at >= 0) rows[at] = updated
            byName[normalize(name)] = updated
            enabledIds.add(row.id)
        }
        val enabled = enabledIds.mapNotNull { id -> rows.find { it.id == id } }
        val rest = rows.filter { it.id !in enabledIds }.sortedBy { it.id }
        return enabled + rest
    }

    fun refreshProgress(current: List<BossRow>): Pair<List<BossRow>, Boolean> {
        val bosses = read()?.optJSONArray("bosses") ?: return current to false
        val byId = HashMap<Int, JSONObject>(bosses.length())
        for (index in 0 until bosses.length()) {
            val item = bosses.optJSONObject(index) ?: continue
            val id = item.optInt("id", -1)
            if (id > 0) byId[id] = item
        }
        var changed = false
        val stashState = stashPieceUnlocks(file.parentFile)
        val next = current.map { row ->
            val item = byId[row.id] ?: return@map row
            val updated = applyProgress(row, item, stashState)
            if (updated == row) row else {
                changed = true
                updated
            }
        }
        return next to changed
    }

    fun readStashLinks(): List<BossStashLink> {
        val bosses = read()?.optJSONArray("bosses") ?: return emptyList()
        val links = mutableListOf<BossStashLink>()
        for (index in 0 until bosses.length()) {
            val boss = bosses.optJSONObject(index) ?: continue
            val name = boss.optString("name").ifBlank { boss.optInt("id").toString() }
            val stash = boss.optJSONArray("stash") ?: continue
            for (pieceIndex in 0 until stash.length()) {
                val piece = stash.optJSONObject(pieceIndex) ?: continue
                val setId = piece.intOrNull("setId") ?: continue
                if (setId <= 0) continue
                links.add(
                    BossStashLink(
                        bossName = name,
                        setId = setId,
                        ingredientId = piece.intOrNull("ingredientId") ?: 0,
                    ),
                )
            }
        }
        return links
    }

    private fun readConfigured(config: JSONObject?): List<ConfigBoss> {
        val bosses = config?.optJSONArray("bosses") ?: return emptyList()
        val parsed = mutableListOf<ConfigBoss>()
        val seen = mutableSetOf<String>()
        for (index in 0 until bosses.length()) {
            val item = bosses.optJSONObject(index) ?: continue
            val name = item.optString("name").trim()
            if (name.isEmpty()) continue
            val key = normalize(name)
            if (!seen.add(key)) continue
            parsed.add(
                ConfigBoss(
                    name = name,
                    stop = normalizeStop(item.optString("stop", "unique_drops")),
                    approach = item.optString("approach", "invites").takeIf { it in approachCodes } ?: "invites",
                    invite = normalizeInvite(item.opt("invite")),
                ),
            )
        }
        return parsed
    }

    private fun applyProgress(
        row: BossRow,
        item: JSONObject,
        stashState: Map<Pair<Int, Int>, Boolean>,
    ): BossRow {
        val storedRemaining = readDrops(item.optJSONArray("remaining"))
        val storedUnlocked = readDrops(item.optJSONArray("unlocked")).toMutableList()
        val still = mutableListOf<DropItem>()
        val opened = mutableListOf<DropItem>()
        for (drop in storedRemaining) {
            val key = drop.zoneId?.let { setId -> drop.entityId?.let { setId to it } }
            if (drop.type == "stash_ingredient" && key != null && stashState[key] == true) {
                opened.add(drop)
            } else {
                still.add(drop)
            }
        }
        for (drop in storedUnlocked) {
            val key = drop.zoneId?.let { setId -> drop.entityId?.let { setId to it } }
            if (drop.type == "stash_ingredient" && key != null && stashState[key] == false) {
                still.add(drop)
            } else {
                opened.add(drop)
            }
        }
        return row.copy(
        killCount = item.optInt("killCount", row.killCount).coerceAtLeast(0),
        remaining = still,
        unlocked = opened,
        rewardExp = item.intOrNull("rewardExp"),
        rewardGold = item.intOrNull("rewardGold"),
        rewardPills = item.intOrNull("rewardPills"),
        rewardUntilLevel = item.intOrNull("rewardUntilLevel"),
        playerLevel = item.intOrNull("playerLevel"),
        rewardEligible = item.boolOrNull("isRewardEligible"),
        mutagens = readNames(item.optJSONArray("mutagens")),
        catalyst = item.optBoolean("catalyst", false),
        )
    }

    private fun readNames(array: JSONArray?): List<String> {
        if (array == null) return emptyList()
        return buildList {
            for (index in 0 until array.length()) {
                val name = array.optString(index).trim()
                if (name.isNotEmpty()) add(name)
            }
        }
    }

    private fun readDrops(array: JSONArray?): List<DropItem> {
        if (array == null) return emptyList()
        val items = mutableListOf<DropItem>()
        for (index in 0 until array.length()) {
            val item = array.optJSONObject(index) ?: continue
            val type = item.optString("type")
            if (!isTrackedDrop(type)) continue
            val name = item.optString("name").ifBlank { "#${item.optInt("entityId")}" }
            items.add(
                DropItem(
                    type = type,
                    name = name,
                    entityId = item.takeIf { it.has("entityId") }?.optInt("entityId"),
                    zoneId = item.takeIf { it.has("zoneId") }?.optInt("zoneId"),
                ),
            )
        }
        return items
    }
}

private data class ConfigBoss(
    val name: String,
    val stop: String,
    val approach: String,
    val invite: String,
)

private val approachCodes = approachLabels.map { it.first }.toSet()

private fun normalize(value: String): String = value.trim().lowercase().split(Regex("\\s+")).joinToString(" ")

private fun normalizeInvite(value: Any?): String = when (value) {
    is Boolean -> if (value) "all" else "none"
    is String -> when (value.trim().lowercase()) {
        "yes", "all" -> "all"
        "clan" -> "clan"
        "no", "none", "" -> "none"
        else -> "none"
    }
    else -> "none"
}