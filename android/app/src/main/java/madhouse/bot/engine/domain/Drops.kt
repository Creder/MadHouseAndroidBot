package madhouse.bot.engine.domain

import madhouse.bot.data.JsonFiles
import madhouse.bot.data.stashPieceUnlocks
import madhouse.bot.engine.EngineRuntime
import madhouse.bot.engine.LogChannel
import madhouse.bot.engine.network.GameApi
import madhouse.bot.engine.network.Stopped
import madhouse.bot.engine.network.n
import madhouse.bot.engine.network.obj
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import kotlin.math.max

private val tracked = setOf("clothing_item", "weapon", "room", "pet", "ornament", "stash_ingredient")

fun logMain(text: String) = EngineRuntime.bridge.postLog(LogChannel.Main, text)
fun logBattle(text: String) = EngineRuntime.bridge.postLog(LogChannel.Battle, text)
fun logWork(text: String) = EngineRuntime.bridge.postLog(LogChannel.Work, text)
fun logWeapon(text: String) = EngineRuntime.bridge.postLog(LogChannel.Weapon, text)
fun logPet(text: String) = EngineRuntime.bridge.postLog(LogChannel.Pet, text)
fun logStat(text: String) = EngineRuntime.bridge.postLog(LogChannel.Stat, text)
fun logFriend(text: String) = EngineRuntime.bridge.postLog(LogChannel.Friend, text)
fun logMutagen(text: String) = EngineRuntime.bridge.postLog(LogChannel.Mutagen, text)
fun logDice(text: String) = EngineRuntime.bridge.postLog(LogChannel.Dice, text)
fun logPoker(text: String) = EngineRuntime.bridge.postLog(LogChannel.Poker, text)
fun logPvp(text: String) = EngineRuntime.bridge.postLog(LogChannel.Pvp, text)
fun logHospital(text: String) = EngineRuntime.bridge.postLog(LogChannel.Hospital, text)
fun logHospitalCraft(text: String) = EngineRuntime.bridge.postLog(LogChannel.HospitalCraft, text)
fun logHospitalCrew(text: String) = EngineRuntime.bridge.postLog(LogChannel.HospitalCrew, text)
fun logHospitalFight(text: String) = EngineRuntime.bridge.postLog(LogChannel.HospitalFight, text)
fun logHospitalBuild(text: String) = EngineRuntime.bridge.postLog(LogChannel.HospitalBuild, text)
fun logEvent(text: String) = EngineRuntime.bridge.postLog(LogChannel.Event, text)
fun logDrop(text: String) = EngineRuntime.bridge.postSessionDrop(text)

fun setEngineActivity(text: String) = EngineRuntime.bridge.postActivity(text)

fun alertQueueEmpty(detail: String) = EngineRuntime.bridge.postAlert("Очередь пуста", detail)

fun alertBotHalted(reason: String) = EngineRuntime.bridge.postHaltAlert(reason)

fun noteSessionDrops(bossName: String, names: List<String>) {
    val clean = names.filter { it.isNotBlank() }
    for (name in clean) logDrop("$bossName: $name")
    if (clean.isNotEmpty()) {
        EngineRuntime.bridge.postUniqueDropAlert("$bossName: ${clean.joinToString(", ")}")
    }
}

class DropDb(private val file: File) {
    val root: JSONObject = if (file.isFile) {
        try {
            JSONObject(file.readText())
        } catch (_: Exception) {
            JSONObject().put("bosses", JSONArray())
        }
    } else {
        JSONObject().put("bosses", JSONArray())
    }

    private fun bosses(): JSONArray =
        root.optJSONArray("bosses") ?: JSONArray().also { root.put("bosses", it) }

    fun find(id: Int): JSONObject? {
        val rows = bosses()
        for (i in 0 until rows.length()) {
            val row = rows.optJSONObject(i) ?: continue
            if (row.optInt("id") == id) return row
        }
        return null
    }

    fun name(id: Int): String = find(id)?.optString("name").orEmpty().ifBlank { id.toString() }

    fun save() {
        JsonFiles.writeJson(file, root, unescapeUnicode = true)
        EngineRuntime.bridge.postDropsChanged()
    }

    fun syncStatistics(api: GameApi): Boolean {
        val payload = api.obj("GET", "/api/bosses/statistics")
        val items = payload.optJSONArray("bosses") ?: return false
        var changed = false
        val rows = bosses()
        for (i in 0 until items.length()) {
            val item = items.optJSONObject(i) ?: continue
            val id = item.n("bossId") ?: item.n("id") ?: continue
            val count = item.n("killCount") ?: 0
            val name = item.optString("nameRu").ifBlank { item.optString("name") }
                .ifBlank { item.optString("nameEn") }
            val record = find(id)
            if (record == null) {
                val fresh = JSONObject().put("id", id).put("name", name.ifBlank { id.toString() })
                    .put("killCount", count).put("remaining", JSONArray())
                    .put("unlocked", JSONArray())
                rows.put(fresh)
                changed = true
                continue
            }
            val merged = max(record.n("killCount") ?: 0, count)
            if ((record.n("killCount") ?: 0) != merged) {
                record.put("killCount", merged)
                changed = true
            }
            if (name.isNotBlank() && record.optString("name") != name) {
                record.put("name", name)
                changed = true
            }
        }
        if (changed) save()
        return changed
    }

    fun recordKill(id: Int) {
        val row = find(id) ?: return
        row.put("killCount", (row.n("killCount") ?: 0) + 1)
        save()
    }

    fun applyReward(id: Int, drops: JSONArray): List<String> {
        val row = find(id) ?: return emptyList()
        val remaining =
            row.optJSONArray("remaining") ?: JSONArray().also { row.put("remaining", it) }
        val unlocked = row.optJSONArray("unlocked") ?: JSONArray().also { row.put("unlocked", it) }
        val moved = mutableListOf<String>()
        val dropIndexes = mutableListOf<Int>()
        for (i in 0 until drops.length()) {
            val drop = drops.optJSONObject(i) ?: continue
            if (drop.optString("type") !in tracked) continue
            val index = matchIndex(remaining, drop)
            if (index < 0) continue
            dropIndexes.add(index)
            moved.add(remaining.optJSONObject(index)?.optString("name").orEmpty())
        }
        dropIndexes.distinct().sortedDescending().forEach { index ->
            val item = remaining.optJSONObject(index)
            if (item != null) unlocked.put(item)
            remaining.remove(index)
        }
        if (moved.isNotEmpty()) {
            markStashOpenedFromDrops(file.parentFile, drops)
            save()
        }
        return moved.filter { it.isNotBlank() }
    }

    fun syncStash(api: GameApi) {
        val dir = file.parentFile ?: return
        writeStashSnapshot(api, dir)
    }

    fun syncFromCard(boss: JSONObject): JSONObject {
        val stashDir = file.parentFile
        val stashState = stashPieceUnlocks(stashDir)
        val fresh = progressOf(boss, stashState.filterValues { it }.keys)
        val id = fresh.optInt("id")
        val previous = find(id)
        if (previous != null) {
            val kills = max(previous.n("killCount") ?: 0, fresh.n("killCount") ?: 0)
            if (kills > 0 || previous.has("killCount")) fresh.put("killCount", kills)
            keepKnownUnlocks(previous, fresh, stashState)
            if (stashDir != null) reconcileStashUnlocks(fresh, stashDir)
            for (key in listOf("floor", "floorNumber", "blockCode", "blockName")) {
                val value = previous.optString(key)
                if (value.isNotBlank()) fresh.put(key, previous.opt(key))
            }
        }
        val rows = bosses()
        for (i in 0 until rows.length()) {
            val row = rows.optJSONObject(i) ?: continue
            if (row.optInt("id") == id) {
                rows.put(i, fresh)
                save()
                return fresh
            }
        }
        rows.put(fresh)
        save()
        return fresh
    }

    fun stopReason(id: Int, stop: String): String? {
        val row = find(id) ?: return null
        val stashDir = file.parentFile
        if (stashDir != null && reconcileStashUnlocks(row, stashDir)) save()
        val remaining = row.optJSONArray("remaining")?.length() ?: 0
        val unlocked = row.optJSONArray("unlocked")?.length() ?: 0
        val dropsDone = remaining + unlocked > 0 && remaining == 0
        val dropsText =
            "одежда, оружие, комнаты, питомцы, татуировки и детали заначек с этого босса уже открыты"
        return when (stop) {
            "never" -> null
            else -> if (dropsDone) dropsText else null
        }
    }
}

private fun progressOf(boss: JSONObject, openedStash: Set<Pair<Int, Int>>): JSONObject {
    val state = boss.obj("state") ?: JSONObject()
    val remaining = JSONArray()
    val unlocked = JSONArray()
    val mutagens = JSONArray()
    val stash = JSONArray()
    var catalyst = false
    val drops = boss.optJSONArray("possibleDrops") ?: JSONArray()
    for (i in 0 until drops.length()) {
        val drop = drops.optJSONObject(i) ?: continue
        when (val type = drop.optString("type")) {
            "stash_ingredient" -> {
                val setId = drop.n("setId")
                val ingredientId = drop.n("ingredientId")
                if (setId != null) {
                    val piece = JSONObject().put("setId", setId)
                    if (ingredientId != null) piece.put("ingredientId", ingredientId)
                    stash.put(piece)
                }
                val name = drop.optString("name").ifBlank { drop.optString("title") }.ifBlank {
                    if (ingredientId != null) "деталь $ingredientId" else "деталь"
                }
                val item = JSONObject().put("type", type).put("name", name)
                if (ingredientId != null) item.put("entityId", ingredientId)
                if (setId != null) item.put("zoneId", setId)
                val opened = setId != null && ingredientId != null && (setId to ingredientId) in openedStash
                if (opened) unlocked.put(item) else remaining.put(item)
            }

            "mutagen" -> {
                val label = drop.optString("name").ifBlank {
                    val kind = drop.optString("mutagenType")
                    val level = drop.n("mutagenLevel")
                    if (kind.isNotBlank() && level != null) "Катализатор $kind-$level" else ""
                }
                if (label.isNotBlank()) mutagens.put(label)
            }

            "activity_item" -> catalyst = true
            else -> {
                if (type !in tracked) continue
                val item = JSONObject().put("type", type).put("name", drop.optString("name"))
                drop.n("entityId")?.let { item.put("entityId", it) }
                drop.n("zoneId")?.let { item.put("zoneId", it) }
                if (drop.obj("playerState")
                        ?.optBoolean("unlockedByBoss") == true
                ) unlocked.put(item) else remaining.put(item)
            }
        }
    }
    val preview = boss.optJSONObject("rewardPreview")
    val name = boss.optString("nameRu").ifBlank { boss.optString("nameEn") }
        .ifBlank { boss.optInt("id").toString() }
    return JSONObject()
        .put("id", boss.optInt("id"))
        .put("name", name)
        .put("nameEn", boss.optString("nameEn"))
        .put("playerLevel", state.opt("playerLevel"))
        .put("rewardUntilLevel", boss.opt("rewardUntilLevel"))
        .put(
            "isRewardEligible",
            if (state.has("isRewardEligible")) state.opt("isRewardEligible") else JSONObject.NULL
        )
        .put("rewardExp", preview.amount("exp"))
        .put("rewardGold", preview.amount("gold"))
        .put("rewardPills", preview.amount("pills"))
        .put("mutagens", mutagens)
        .put("catalyst", catalyst)
        .put("stash", stash)
        .put("remaining", remaining)
        .put("unlocked", unlocked)
}

private fun markStashOpenedFromDrops(dir: File?, drops: JSONArray) {
    val folder = dir ?: return
    val stashFile = File(folder, "stash.json")
    if (!stashFile.isFile) return
    val root = try {
        JSONObject(stashFile.readText())
    } catch (_: Exception) {
        return
    }
    val sets = root.optJSONArray("sets") ?: return
    var changed = false
    for (index in 0 until drops.length()) {
        val drop = drops.optJSONObject(index) ?: continue
        if (drop.optString("type") != "stash_ingredient") continue
        val setId = drop.n("setId") ?: drop.n("zoneId") ?: continue
        val ingredientId = drop.n("ingredientId") ?: continue
        for (setIndex in 0 until sets.length()) {
            val set = sets.optJSONObject(setIndex) ?: continue
            if (set.optInt("id") != setId) continue
            val pieces = set.optJSONArray("pieces") ?: continue
            for (pieceIndex in 0 until pieces.length()) {
                val piece = pieces.optJSONObject(pieceIndex) ?: continue
                if (piece.optInt("id") != ingredientId) continue
                if (!piece.optBoolean("purchaseUnlocked", false)) {
                    piece.put("purchaseUnlocked", true)
                    changed = true
                }
            }
        }
    }
    if (changed) JsonFiles.writeJson(stashFile, root, unescapeUnicode = true)
}

private fun stashKey(item: JSONObject): Pair<Int, Int>? {
    val setId = item.n("zoneId") ?: return null
    val ingredientId = item.n("entityId") ?: return null
    return setId to ingredientId
}

private fun reconcileStashUnlocks(row: JSONObject, dir: File): Boolean {
    val state = stashPieceUnlocks(dir)
    if (state.isEmpty()) return false
    val remaining = row.optJSONArray("remaining") ?: JSONArray().also { row.put("remaining", it) }
    val unlocked = row.optJSONArray("unlocked") ?: JSONArray().also { row.put("unlocked", it) }
    var changed = false
    val promote = mutableListOf<Int>()
    for (index in 0 until remaining.length()) {
        val item = remaining.optJSONObject(index) ?: continue
        if (item.optString("type") != "stash_ingredient") continue
        val key = stashKey(item) ?: continue
        if (state[key] == true) promote.add(index)
    }
    if (promote.isNotEmpty()) {
        promote.sortedDescending().forEach { index ->
            unlocked.put(remaining.optJSONObject(index))
            remaining.remove(index)
        }
        changed = true
    }
    val demote = mutableListOf<Int>()
    for (index in 0 until unlocked.length()) {
        val item = unlocked.optJSONObject(index) ?: continue
        if (item.optString("type") != "stash_ingredient") continue
        val key = stashKey(item) ?: continue
        if (state[key] == false) demote.add(index)
    }
    if (demote.isNotEmpty()) {
        demote.sortedDescending().forEach { index ->
            remaining.put(unlocked.optJSONObject(index))
            unlocked.remove(index)
        }
        changed = true
    }
    return changed
}

private fun JSONObject?.amount(field: String): Any {
    val value = this?.n(field) ?: return JSONObject.NULL
    return value
}

private fun keepKnownUnlocks(
    previous: JSONObject,
    fresh: JSONObject,
    stashState: Map<Pair<Int, Int>, Boolean>,
) {
    val prevUnlocked = previous.optJSONArray("unlocked") ?: return
    if (prevUnlocked.length() == 0) return
    val remaining = fresh.optJSONArray("remaining") ?: return
    val unlocked = fresh.optJSONArray("unlocked") ?: JSONArray().also { fresh.put("unlocked", it) }
    val have = (0 until unlocked.length()).mapNotNull { dropKey(unlocked.optJSONObject(it)) }.toMutableSet()
    val move = mutableListOf<Int>()
    for (index in 0 until remaining.length()) {
        val item = remaining.optJSONObject(index) ?: continue
        if (item.optString("type") == "stash_ingredient") {
            val piece = stashKey(item)
            if (piece != null && stashState[piece] == false) continue
        }
        val key = dropKey(item) ?: continue
        if (key in have) {
            move.add(index)
            continue
        }
        if (unlockedContains(prevUnlocked, item)) {
            move.add(index)
            have.add(key)
        }
    }
    if (move.isEmpty()) return
    move.sortedDescending().forEach { index ->
        unlocked.put(remaining.optJSONObject(index))
        remaining.remove(index)
    }
}

private fun unlockedContains(unlocked: JSONArray, item: JSONObject): Boolean {
    val key = dropKey(item) ?: return false
    for (index in 0 until unlocked.length()) {
        if (dropKey(unlocked.optJSONObject(index)) == key) return true
    }
    return false
}

private fun dropKey(item: JSONObject?): String? {
    if (item == null) return null
    val type = item.optString("type")
    if (type.isBlank()) return null
    val entity = item.n("entityId")
    if (entity != null) return "$type#$entity"
    val name = item.optString("name")
    if (name.isBlank()) return null
    val zone = item.n("zoneId")
    return "$type:$name:${zone ?: ""}"
}

private fun matchIndex(remaining: JSONArray, drop: JSONObject): Int {
    val entity = drop.n("entityId") ?: drop.n("ingredientId")
    if (entity != null) {
        for (i in 0 until remaining.length()) {
            val item = remaining.optJSONObject(i) ?: continue
            if (item.optString("type") == drop.optString("type") && item.n("entityId") == entity) return i
        }
    }
    val name = drop.optString("name")
    if (name.isBlank()) return -1
    val hits = (0 until remaining.length()).filter { index ->
        val item = remaining.optJSONObject(index) ?: return@filter false
        item.optString("type") == drop.optString("type") && item.optString("name") == name
    }
    return if (hits.size == 1) hits[0] else -1
}

fun sleepMs(ms: Long, stopped: () -> Boolean) {
    var left = ms
    while (left > 0) {
        if (stopped()) throw Stopped()
        val step = minOf(left, 200)
        Thread.sleep(step)
        left -= step
    }
}

fun extraDelay(minMs: Long, maxMs: Long, stopped: () -> Boolean) {
    if (maxMs <= 0) return
    val low = minOf(minMs, maxMs)
    val high = maxOf(minMs, maxMs)
    val wait = if (high == low) low else low + (Math.random() * (high - low)).toLong()
    sleepMs(wait, stopped)
}

fun parseUtc(value: String?): Long? {
    if (value.isNullOrBlank()) return null
    val normalized = value.trim()
        .replace(Regex("""(\.\d{6})\d+"""), "$1")
        .replace("Z", "+00:00")
    return try {
        java.time.OffsetDateTime.parse(normalized).toInstant().toEpochMilli()
    } catch (_: Exception) {
        null
    }
}
