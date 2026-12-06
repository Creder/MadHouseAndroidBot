package madhouse.bot.engine.domain

import android.content.Context
import madhouse.bot.data.JsonFiles
import madhouse.bot.engine.BotEngine
import madhouse.bot.engine.EngineRuntime
import madhouse.bot.engine.network.ApiError
import madhouse.bot.engine.network.GameApi
import madhouse.bot.engine.network.n
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.URLEncoder
import java.time.Instant
import kotlin.random.Random

private val floorCodes = listOf(
    "A", "B", "C", "D", "E", "F", "G", "H", "I", "J", "K", "L", "M", "N", "O", "$",
)

fun scanWorks(context: Context): String {
    val api = apiOrNull(context) ?: return "Нет сессии Telegram"
    logWork("Скан работенки…")
    val floors = readFloors(api)
    val found = JSONArray()
    var paused = false
    val seenBlocks = mutableSetOf<String>()
    for (floor in floors) {
        if (!floor.available) continue
        if (floor.code !in floorCodes) {
            logWork("Этаж ${floor.code} открыт, в карте его нет, пропускаю")
            continue
        }
        if (paused) sleepMs(Random.nextLong(2000, 3001)) { false }
        paused = true
        val info = floorInfo(api, floor.code) ?: continue
        val departments = info.optJSONArray("departments")
        if (departments == null) {
            logWork("Этаж ${floor.code}: в ответе нет блоков")
            continue
        }
        val floorNumber = floor.number ?: (floorCodes.indexOf(floor.code) + 1)
        var first = true
        for (index in 0 until departments.length()) {
            val dept = departments.optJSONObject(index) ?: continue
            if (!dept.optBoolean("unlocked")) continue
            val block = dept.optString("blockCode").trim()
            if (block.isEmpty() || !seenBlocks.add(block)) continue
            val segment = block.takeLastWhile { it.isDigit() }.toIntOrNull() ?: continue
            if (segment <= 0) continue
            val workId = (floorNumber - 1) * 3 + segment
            if (!first) sleepMs(400) { false }
            first = false
            val opened = openScanned(api, workId, block) ?: continue
            val title = opened.optString("title").trim()
            if (title.isEmpty()) {
                logWork("$block: в ответе нет названия локации")
                continue
            }
            val row = JSONObject()
                .put("id", workId)
                .put("title", title)
                .put("cycles", opened.n("completedCycles") ?: 0)
                .put("floor", floor.code)
                .put("floorNumber", floorNumber)
                .put("blockCode", block)
                .put("blockName", dept.optString("name"))
            val stashSetId = opened.n("stashSetId")
            if (stashSetId != null && stashSetId > 0) row.put("stashSetId", stashSetId)
            found.put(row)
        }
    }
    val file = File(context.filesDir, "works.json")
    writeCatalog(
        file,
        JSONObject()
            .put("updatedAt", Instant.now().toString().take(19) + "Z")
            .put("works", found),
    )
    logWork("Локации работ: ${found.length()} (записано в works.json)")
    logWork("Скан работенки завершён")
    return "Работенка: ${found.length()} локаций"
}

fun refreshStash(context: Context): String {
    val api = apiOrNull(context) ?: return "Нет сессии Telegram"
    logWork("Читаю заначки…")
    val count = writeStashSnapshot(api, context.filesDir)
    logWork("Заначки: $count")
    return "Заначки: $count"
}

fun writeStashSnapshot(api: GameApi, filesDir: File): Int {
    val payload = api.obj("GET", "/api/stash/sets")
    val sets = payload.optJSONArray("sets") ?: JSONArray()
    val saved = JSONArray()
    for (index in 0 until sets.length()) {
        val set = sets.optJSONObject(index) ?: continue
        val id = set.n("setId") ?: continue
        val kind = set.optString("kind")
        val pieces = JSONArray()
        if (kind == "composite") {
            val required = set.optJSONArray("requiredSets") ?: JSONArray()
            for (pieceIndex in 0 until required.length()) {
                val part = required.optJSONObject(pieceIndex) ?: continue
                pieces.put(
                    JSONObject()
                        .put("id", part.n("setId") ?: 0)
                        .put("owned", part.n("owned") ?: 0)
                        .put("title", part.optString("title"))
                        .put("purchaseUnlocked", part.optBoolean("purchaseUnlocked", false)),
                )
            }
        } else {
            val ingredients = set.optJSONArray("ingredients") ?: JSONArray()
            for (pieceIndex in 0 until ingredients.length()) {
                val part = ingredients.optJSONObject(pieceIndex) ?: continue
                pieces.put(
                    JSONObject()
                        .put("id", part.n("ingredientId") ?: (pieceIndex + 1))
                        .put("owned", part.n("owned") ?: 0)
                        .put("purchaseUnlocked", part.optBoolean("purchaseUnlocked", false)),
                )
            }
        }
        saved.put(
            JSONObject()
                .put("id", id)
                .put("title", set.optString("title"))
                .put("description", set.optString("description"))
                .put("kind", kind)
                .put("crafted", set.n("craftedCount") ?: 0)
                .put("sortOrder", set.n("sortOrder") ?: id)
                .put("pieces", pieces),
        )
    }
    writeCatalog(
        File(filesDir, "stash.json"),
        JSONObject()
            .put("updatedAt", Instant.now().toString().take(19) + "Z")
            .put("sets", saved),
    )
    return saved.length()
}

fun scanGear(context: Context): String {
    val api = apiOrNull(context) ?: return "Нет сессии Telegram"
    logWeapon("Скан оружия…")
    logPet("Скан питомцев…")
    val weapons = catalog(api, 1, "weaponId")
    val pets = catalog(api, 9, "petId")
    val file = File(context.filesDir, "gear.json")
    writeCatalog(
        file,
        JSONObject()
            .put("updatedAt", Instant.now().toString().take(19) + "Z")
            .put("weapons", weapons)
            .put("pets", pets),
    )
    logWeapon("Оружие: ${weapons.length()}")
    logPet("Питомцы: ${pets.length()}")
    logWeapon("Скан оружия завершён")
    logPet("Скан питомцев завершён")
    return "Оружие ${weapons.length()}, питомцы ${pets.length()}"
}

fun scanBosses(context: Context): String {
    val api = apiOrNull(context) ?: return "Нет сессии Telegram"
    try {
        val stash = writeStashSnapshot(api, context.filesDir)
        logMain("Заначки обновлены: $stash")
    } catch (error: Exception) {
        logMain("Заначки не обновил: ${error.message ?: error.javaClass.simpleName}")
    }
    val file = File(context.filesDir, "boss_drops.json")
    val ids = bossIds(file)
    if (ids.isEmpty()) return "В базе нет боссов"
    logMain("Скан боссов: ${ids.size}")
    val db = DropDb(file)
    var done = 0
    var failed = 0
    var paused = false
    for (id in ids) {
        if (paused) sleepMs(Random.nextLong(2000, 3001)) { false }
        paused = true
        var waits = 0
        while (true) {
            try {
                val card = api.obj("GET", "/api/bosses/$id")
                db.syncFromCard(card)
                val level = card.optJSONObject("state")?.n("playerLevel")
                if (level != null) EngineRuntime.player.noteLevel(level.toLong())
                done++
                if (done % 10 == 0 || done == ids.size) logMain("Скан боссов: $done/${ids.size}")
                break
            } catch (error: ApiError) {
                if (error.status == 429 && waits < 5) {
                    waits++
                    val wait = rateLimitWait(error)
                    logMain("Босс $id: лимит запросов, жду ${wait / 1000} с и повторяю")
                    sleepMs(wait) { false }
                    continue
                }
                failed++
                logMain("Босс $id: $error")
                break
            }
        }
    }
    logMain("Скан боссов завершён: $done, ошибок $failed")
    return "Боссы: обновлено $done"
}

private fun rateLimitWait(error: ApiError): Long {
    val retry = (error.payload as? JSONObject)?.optDouble("retryAfterSeconds", 2.0) ?: 2.0
    val seconds = if (retry.isFinite()) retry else 2.0
    return (seconds * 1000).toLong().coerceIn(2_000, 120_000)
}

private fun bossIds(file: File): List<Int> {
    if (!file.isFile) return emptyList()
    val root = try {
        JSONObject(file.readText())
    } catch (_: Exception) {
        return emptyList()
    }
    val bosses = root.optJSONArray("bosses") ?: return emptyList()
    val ids = mutableListOf<Int>()
    for (index in 0 until bosses.length()) {
        val id = bosses.optJSONObject(index)?.optInt("id", -1) ?: -1
        if (id > 0) ids.add(id)
    }
    return ids.distinct()
}

private data class FloorHead(val code: String, val number: Int?, val available: Boolean)

private fun apiOrNull(context: Context): GameApi? {
    val token = BotEngine.freshToken(context)
    if (token.isBlank()) return null
    return GameApi(token, { BotEngine.renewToken(context) }, { false })
}

private fun readFloors(api: GameApi): List<FloorHead> {
    val rows = when (val payload = api.request("GET", "/api/floors")) {
        is JSONArray -> payload
        is JSONObject -> payload.optJSONArray("floors") ?: payload.optJSONArray("items")
        ?: JSONArray()

        else -> JSONArray()
    }
    val floors = mutableListOf<FloorHead>()
    for (index in 0 until rows.length()) {
        val row = rows.optJSONObject(index) ?: continue
        val code = row.optString("code").trim()
        if (code.isEmpty()) continue
        floors.add(FloorHead(code, row.n("number"), row.optBoolean("isAvailable")))
    }
    return floors
}

private fun floorInfo(api: GameApi, code: String): JSONObject? {
    val path = "/api/floors/" + URLEncoder.encode(code, Charsets.UTF_8.name()) + "/info"
    repeat(2) { attempt ->
        try {
            return api.obj("GET", path)
        } catch (error: ApiError) {
            if (error.status == 429 && attempt == 0) {
                logWork("Этаж $code: лимит запросов, жду и повторяю")
                sleepMs(2500) { false }
            } else {
                logWork("Этаж $code: не прочитал блоки ($error)")
                return null
            }
        }
    }
    return null
}

private fun openScanned(api: GameApi, workId: Int, block: String): JSONObject? {
    repeat(4) { attempt ->
        try {
            return api.obj(
                "POST",
                "/api/works/open",
                JSONObject().put("workId", workId).put("locale", "ru")
            )
        } catch (error: ApiError) {
            if (error.status == 429 && attempt < 3) {
                logWork("$block: лимит запросов, жду")
                sleepMs(2000) { false }
            } else {
                logWork("$block: работенку не прочитал ($error)")
                return null
            }
        }
    }
    return null
}

private fun catalog(api: GameApi, category: Int, idKey: String): JSONArray {
    val payload = api.obj("GET", "/api/clothing/by-category/$category")
    val raw = payload.optJSONArray("items") ?: JSONArray()
    val items = JSONArray()
    for (index in 0 until raw.length()) {
        val row = raw.optJSONObject(index) ?: continue
        if (!row.optBoolean("owned")) continue
        val id = row.n(idKey) ?: continue
        val name = row.optString("name").trim().ifBlank { "#$id" }
        val cap = minOf(row.n("maxLevel") ?: 50, 50)
        val item = JSONObject()
            .put("id", id)
            .put("name", name)
            .put("level", row.n("level") ?: 0)
            .put("max_level", cap)
            .put("equipped", row.optBoolean("equipped"))
        val costs = madhouse.bot.data.costsFromOptions(row.optJSONArray("upgradeOptions"))
        if (costs.length() > 0) item.put("costs", costs)
        items.put(item)
    }
    return items
}

private fun writeCatalog(file: File, root: JSONObject) {
    JsonFiles.writeJson(file, root, unescapeUnicode = true)
}
