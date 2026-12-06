package madhouse.bot.data.repository

import madhouse.bot.data.GearItem
import madhouse.bot.data.StashPiece
import madhouse.bot.data.StashSet
import madhouse.bot.data.WorkRow
import madhouse.bot.data.normalizeUpgradeCurrency
import madhouse.bot.data.upgradeCost
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

data class GearLoadResult(
    val weaponCurrency: String,
    val petCurrency: String,
    val gear: List<GearItem>,
)

class WorksGearRepository(filesDir: File) {
    val worksFile: File = File(filesDir, "works.json")
    val gearFile: File = File(filesDir, "gear.json")
    val stashFile: File = File(filesDir, "stash.json")

    fun readWorks() = LocalJson.read(worksFile)
    fun readGear() = LocalJson.read(gearFile)
    fun readStash() = LocalJson.read(stashFile)

    fun loadStash(): List<StashSet> {
        val items = readStash()?.optJSONArray("sets") ?: return emptyList()
        val sets = mutableListOf<StashSet>()
        for (index in 0 until items.length()) {
            val item = items.optJSONObject(index) ?: continue
            val id = item.optInt("id", -1)
            if (id <= 0) continue
            val rawPieces = item.optJSONArray("pieces") ?: JSONArray()
            val pieces = mutableListOf<StashPiece>()
            for (pieceIndex in 0 until rawPieces.length()) {
                val piece = rawPieces.optJSONObject(pieceIndex) ?: continue
                pieces.add(
                    StashPiece(
                        id = piece.optInt("id", pieceIndex + 1),
                        owned = piece.optInt("owned", 0).coerceAtLeast(0),
                        title = piece.optString("title"),
                        purchaseUnlocked = piece.has("purchaseUnlocked") && piece.optBoolean("purchaseUnlocked"),
                    ),
                )
            }
            sets.add(
                StashSet(
                    id = id,
                    title = item.optString("title").ifBlank { "Набор $id" },
                    description = item.optString("description"),
                    kind = item.optString("kind"),
                    crafted = item.optInt("crafted", 0).coerceAtLeast(0),
                    sortOrder = item.optInt("sortOrder", id),
                    pieces = pieces,
                ),
            )
        }
        return sets
    }

    fun loadWorks(config: JSONObject?): List<WorkRow> {
        val picked = mutableSetOf<Int>()
        val ids = config?.optJSONArray("work_ids")
        if (ids != null) {
            for (index in 0 until ids.length()) {
                val id = ids.optInt(index)
                if (id > 0) picked.add(id)
            }
        }
        val items = readWorks()?.optJSONArray("works") ?: return emptyList()
        val rows = mutableListOf<WorkRow>()
        for (index in 0 until items.length()) {
            val item = items.optJSONObject(index) ?: continue
            val id = item.optInt("id", -1)
            if (id <= 0) continue
            val floorNumber = if (item.has("floorNumber") && !item.isNull("floorNumber")) {
                item.optInt("floorNumber", 10_000)
            } else {
                10_000
            }
            val stashSetId = item.intOrNull("stashSetId")?.takeIf { it > 0 }
            rows.add(
                WorkRow(
                    id = id,
                    title = item.optString("title").ifBlank { id.toString() },
                    cycles = item.optInt("cycles", 0).coerceAtLeast(0),
                    floor = item.optString("floor"),
                    floorNumber = floorNumber,
                    blockCode = item.optString("blockCode"),
                    blockName = item.optString("blockName"),
                    enabled = id in picked,
                    stashSetId = stashSetId,
                ),
            )
        }
        return rows
    }

    fun refreshWorks(current: List<WorkRow>): Pair<List<WorkRow>, Boolean> {
        val items = readWorks()?.optJSONArray("works") ?: return current to false
        val cycles = HashMap<Int, Int>(items.length())
        val stashIds = HashMap<Int, Int>()
        for (index in 0 until items.length()) {
            val item = items.optJSONObject(index) ?: continue
            val id = item.optInt("id", -1)
            if (id <= 0) continue
            cycles[id] = item.optInt("cycles", 0)
            val setId = item.intOrNull("stashSetId")
            if (setId != null && setId > 0) stashIds[id] = setId
        }
        var changed = false
        val next = current.map { row ->
            val count = cycles[row.id] ?: return@map row
            val setId = stashIds[row.id] ?: row.stashSetId
            if (count == row.cycles && setId == row.stashSetId) row else {
                changed = true
                row.copy(cycles = count, stashSetId = setId)
            }
        }
        return next to changed
    }

    fun loadGear(config: JSONObject?, configRepo: ConfigRepository): GearLoadResult {
        val weaponCurrency = normalizeUpgradeCurrency(config?.optString("upgrade_weapon_currency"))
        val petCurrency = normalizeUpgradeCurrency(config?.optString("upgrade_pet_currency"))
        val file = readGear()
        val picks = pickedIds(config)
        val gear = if (file == null) emptyList() else readGearRows(file, picks, weaponCurrency, petCurrency)
        if (file != null && config != null) {
            val keptWeapons = gear.filter { it.kind == "weapon" && it.picked }.map { it.id }.toSet()
            val keptPets = gear.filter { it.kind == "pet" && it.picked }.map { it.id }.toSet()
            if (keptWeapons != picks.first || keptPets != picks.second) {
                val weapons = gear.filter { it.kind == "weapon" && it.picked && !it.locked }.map { it.id }
                val pets = gear.filter { it.kind == "pet" && it.picked && !it.locked }.map { it.id }
                configRepo.writeGearPicks(weapons, pets)
            }
        }
        return GearLoadResult(weaponCurrency, petCurrency, gear)
    }

    fun refreshGear(
        current: List<GearItem>,
        config: JSONObject?,
        weaponCurrency: String,
        petCurrency: String,
    ): List<GearItem>? {
        val file = readGear() ?: return null
        return readGearRows(file, pickedIds(config), weaponCurrency, petCurrency)
            .let { fresh -> if (fresh == current) null else fresh }
    }

    fun gearFromConfig(
        config: JSONObject?,
        weaponCurrency: String,
        petCurrency: String,
    ): List<GearItem>? {
        val file = readGear() ?: return null
        return readGearRows(file, pickedIds(config), weaponCurrency, petCurrency)
    }

    private fun pickedIds(config: JSONObject?): Pair<Set<Int>, Set<Int>> {
        fun ids(key: String): Set<Int> {
            val array = config?.optJSONArray(key) ?: return emptySet()
            return buildSet {
                for (index in 0 until array.length()) {
                    val id = array.optInt(index)
                    if (id > 0) add(id)
                }
            }
        }
        return ids("upgrade_weapons") to ids("upgrade_pets")
    }

    private fun readGearRows(
        file: JSONObject,
        picks: Pair<Set<Int>, Set<Int>>,
        weaponCurrency: String,
        petCurrency: String,
    ): List<GearItem> {
        fun rows(key: String, kind: String, picked: Set<Int>, currency: String): List<GearItem> {
            val array = file.optJSONArray(key) ?: return emptyList()
            val items = mutableListOf<GearItem>()
            for (index in 0 until array.length()) {
                val row = array.optJSONObject(index) ?: continue
                val id = row.optInt("id", -1)
                if (id <= 0) continue
                val level = row.optInt("level", 0).coerceAtLeast(0)
                val cap = row.optInt("max_level", 50).coerceAtLeast(1)
                val item = GearItem(
                    kind = kind,
                    id = id,
                    name = row.optString("name").ifBlank { "#$id" },
                    level = level,
                    maxLevel = cap,
                    cost = upgradeCost(row, currency),
                    equipped = row.optBoolean("equipped"),
                    picked = id in picked,
                )
                items.add(item.copy(picked = item.picked && !item.locked))
            }
            return items
        }
        return rows("weapons", "weapon", picks.first, weaponCurrency) +
            rows("pets", "pet", picks.second, petCurrency)
    }
}