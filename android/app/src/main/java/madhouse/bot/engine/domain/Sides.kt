package madhouse.bot.engine.domain

import madhouse.bot.data.JsonFiles
import madhouse.bot.data.Settings
import madhouse.bot.engine.network.ApiError
import madhouse.bot.engine.network.GameApi
import madhouse.bot.engine.network.Stopped
import madhouse.bot.engine.network.n
import madhouse.bot.engine.network.obj
import madhouse.bot.engine.network.op
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** Работы идут своим циклом и не ждут бои. Настройки перечитываются перед каждым проходом. */
suspend fun runWorksLoop(
    token: String,
    renew: () -> String,
    worksFile: File,
    loadSettings: () -> Settings,
    stopped: () -> Boolean,
) {
    val api = GameApi(token, renew, stopped)
    while (currentCoroutineContext().isActive && !stopped()) {
        val settings = try {
            loadSettings()
        } catch (error: Exception) {
            logWork("Настройки: ${error.message ?: error.javaClass.simpleName}")
            delay(30_000)
            continue
        }
        if (settings.workIds.isEmpty()) {
            delay(30_000)
            continue
        }
        try {
            runWorks(api, settings.workIds, settings.delayMin, settings.delayMax, worksFile, stopped)
        } catch (_: Stopped) {
            break
        } catch (error: ApiError) {
            logWork("ошибка API: $error")
        } catch (error: Exception) {
            logWork("ошибка: ${error.message ?: error.javaClass.simpleName}")
        }
        delay(60_000)
    }
}

fun runWorks(
    api: GameApi,
    workIds: List<Int>,
    delayMin: Long,
    delayMax: Long,
    worksFile: File,
    stopped: () -> Boolean
) {
    for (workId in workIds) {
        if (stopped()) throw Stopped()
        val state = try {
            openWork(api, workId, stopped)
        } catch (error: ApiError) {
            logWork("Работенка $workId не открылась: $error")
            continue
        }
        rememberWorkStash(worksFile, workId, state)
        var current = state
        var reopened = false
        val place = current.optString("title").ifBlank { workId.toString() }
        while (true) {
            if (stopped()) throw Stopped()
            val task = nextTask(current.optJSONArray("tasks"))
            if (task == null) {
                if (reopened) {
                    logWork("$place: открытых работ нет")
                    break
                }
                current = openWork(api, workId, stopped)
                rememberWorkStash(worksFile, workId, current)
                reopened = true
                continue
            }
            reopened = false
            val cost = task.n("energyCost")
            val taskId = task.n("id")
            val energy = energyOf(current)
            if (cost == null || taskId == null) break
            if (energy == null || energy < cost) {
                logWork("$place: энергии ${energy ?: "—"}, нужно $cost")
                break
            }
            val before = task.n("progress")
            extraDelay(delayMin, delayMax, stopped)
            val result = try {
                api.obj(
                    "POST",
                    "/api/works/tasks/perform",
                    JSONObject()
                        .put("workId", workId)
                        .put("taskId", taskId)
                        .put("locale", "ru")
                        .put("operationId", op("work-$workId-task-$taskId")),
                )
            } catch (error: ApiError) {
                logWork("$place: не выполнил работу: $error")
                break
            }
            if (result.opt("success") == false) {
                logWork("$place: не выполнил работу: ${result.optString("error")}")
                break
            }
            val left = energyOf(result)
            val cycles = result.n("completedCycles")
            if (cycles != null) noteWorkCycles(worksFile, result.n("workId") ?: workId, cycles)
            if (result.optBoolean("cycleCompleted")) logWork("$place: все работы выполнены, энергия ${left ?: "—"}")
            else logWork("$place: энергия ${left ?: "—"}")
            val progress = result.optJSONArray("tasks")?.let { tasks ->
                (0 until tasks.length()).firstNotNullOfOrNull {
                    tasks.optJSONObject(it)?.takeIf { row -> row.n("id") == taskId }?.n("progress")
                }
            }
            if (!result.optBoolean("cycleCompleted") && progress == before) {
                logWork("$place: прогресс не сдвинулся")
                break
            }
            current = result
        }
    }
}

private fun openWork(api: GameApi, workId: Int, stopped: () -> Boolean): JSONObject {
    repeat(4) { attempt ->
        try {
            return api.obj(
                "POST",
                "/api/works/open",
                JSONObject().put("workId", workId).put("locale", "ru")
            )
        } catch (error: ApiError) {
            if (error.status != 429 || attempt == 3) throw error
            sleepMs(2000, stopped)
        }
    }
    return JSONObject()
}

private fun energyOf(payload: JSONObject): Int? =
    payload.obj("energy")?.n("current") ?: payload.n("playerEnergy")

private fun rememberWorkStash(file: File, workId: Int, payload: JSONObject) {
    val setId = payload.n("stashSetId") ?: return
    if (!file.isFile || workId <= 0 || setId <= 0) return
    val root = try {
        JSONObject(file.readText())
    } catch (_: Exception) {
        return
    }
    val works = root.optJSONArray("works") ?: return
    for (index in 0 until works.length()) {
        val row = works.optJSONObject(index) ?: continue
        if (row.optInt("id") != workId) continue
        if (row.optInt("stashSetId", -1) == setId) return
        row.put("stashSetId", setId)
        writePretty(file, root)
        return
    }
}

private fun noteWorkCycles(file: File, workId: Int, cycles: Int) {
    if (!file.isFile || workId <= 0) return
    val root = try {
        JSONObject(file.readText())
    } catch (_: Exception) {
        return
    }
    val works = root.optJSONArray("works") ?: return
    var found = false
    for (index in 0 until works.length()) {
        val row = works.optJSONObject(index) ?: continue
        if (row.optInt("id") == workId) {
            row.put("cycles", cycles)
            found = true
            break
        }
    }
    if (!found) return
    JsonFiles.writeJson(file, root, unescapeUnicode = true)
}

private fun nextTask(tasks: JSONArray?): JSONObject? {
    if (tasks == null) return null
    val rows =
        (0 until tasks.length()).mapNotNull { tasks.optJSONObject(it) }.sortedBy { it.n("id") ?: 0 }
    return rows.firstOrNull { task ->
        if (task.optBoolean("completed")) return@firstOrNull false
        val progress = task.n("progress")
        val required = task.n("required")
        !(progress != null && required != null && required > 0 && progress >= required)
    }
}

fun runGear(
    api: GameApi,
    weapons: List<Int>,
    pets: List<Int>,
    weaponCurrency: String,
    petCurrency: String,
    gearFile: File,
    stopped: () -> Boolean,
) {
    val targets = weapons.map { "weapon" to it } + pets.map { "pet" to it }
    if (targets.isEmpty()) return
    var broke = false
    for ((kind, id) in targets) {
        if (stopped()) throw Stopped()
        if (broke) break
        val label = if (kind == "weapon") "оружие #$id" else "питомец #$id"
        val currency = madhouse.bot.data.normalizeUpgradeCurrency(
            if (kind == "weapon") weaponCurrency else petCurrency,
        )
        val selected = if (kind == "weapon") {
            api.obj("PUT", "/api/weapons/select", JSONObject().put("weaponId", id))
        } else {
            api.obj("PUT", "/api/pets/select", JSONObject().put("petId", id))
        }
        if (selected.opt("success") == false) {
            logGear("не выбрал $label")
            continue
        }
        while (true) {
            if (stopped()) throw Stopped()
            val payload = if (kind == "weapon") api.obj("GET", "/api/weapons/$id") else api.obj(
                "GET",
                "/api/pets/$id"
            )
            val node = payload.obj(kind) ?: JSONObject()
            val level = node.n("level") ?: 0
            val cap = minOf(node.n("maxLevel") ?: 50, 50)
            val cost = (node.optJSONArray("upgradeOptions") ?: JSONArray()).let { options ->
                (0 until options.length()).firstNotNullOfOrNull { index ->
                    options.optJSONObject(index)?.takeIf { it.optString("currency") == currency }
                        ?.n("currentCost")
                }
            }
            if (level >= cap) {
                logGear("$label уже $level/$cap")
                noteGear(gearFile, kind, id, level, cap, cost, currency)
                break
            }
            if (cost == null || cost <= 0) break
            sleepMs(700, stopped)
            val body = JSONObject().put("currency", currency).put("operationId", op())
            if (kind == "weapon") body.put("weaponId", id) else body.put("petId", id)
            val path = if (kind == "weapon") "/api/weapons/upgrade" else "/api/pets/upgrade"
            val result = try {
                api.obj("POST", path, body)
            } catch (error: ApiError) {
                if (error.status == 429) {
                    sleepMs(2000, stopped)
                    continue
                }
                logGear("не прокачал $label: $error")
                broke = true
                break
            }
            if (result.opt("success") == false) {
                logGear("не прокачал $label: ${result.optString("error")}")
                broke = true
                break
            }
            val before = result.n("levelBefore")
            val after = result.n("levelAfter")
            val succeeded = result.optBoolean("upgradeSucceeded", true)
            if (succeeded && before != null && after != null) {
                logGear("$label: $before → $after")
            } else {
                val spent = result.n("chargedAmount")
                val spentText = if (spent != null) ", −$spent" else ""
                logGear("$label: мимо, ${after ?: level}/$cap$spentText")
            }
            noteGear(gearFile, kind, id, after ?: level, cap, cost, currency)
            if ((after ?: level) >= cap) break
        }
    }
}

private fun noteGear(
    file: File,
    kind: String,
    id: Int,
    level: Int,
    cap: Int,
    cost: Int?,
    currency: String
) {
    if (!file.isFile) return
    val root = try {
        JSONObject(file.readText())
    } catch (_: Exception) {
        return
    }
    val key = if (kind == "weapon") "weapons" else "pets"
    val rows = root.optJSONArray(key) ?: return
    for (index in 0 until rows.length()) {
        val row = rows.optJSONObject(index) ?: continue
        if (row.optInt("id") != id) continue
        row.put("level", level)
        row.put("max_level", cap)
        if (cost != null) {
            val costs = row.optJSONObject("costs") ?: JSONObject().also { row.put("costs", it) }
            costs.put(currency, cost)
        }
        break
    }
    writePretty(file, root)
}

private fun writePretty(file: File, root: JSONObject) {
    JsonFiles.writeJson(file, root, unescapeUnicode = true)
}

/** Крафт катализаторов идёт своим циклом и не ждёт бои. */
suspend fun runMutagenCraftLoop(
    token: String,
    renew: () -> String,
    loadSettings: () -> Settings,
    stopped: () -> Boolean,
) {
    val api = GameApi(token, renew, stopped)
    while (currentCoroutineContext().isActive && !stopped()) {
        val settings = try {
            loadSettings()
        } catch (error: Exception) {
            logMutagen("Настройки: ${error.message ?: error.javaClass.simpleName}")
            delay(30_000)
            continue
        }
        if (!settings.mutagens || settings.mutagenTargets.isEmpty()) {
            delay(30_000)
            continue
        }
        val crafted = try {
            runMutagens(api, settings.mutagenTargets, stopped)
        } catch (_: Stopped) {
            break
        } catch (error: ApiError) {
            logMutagen("ошибка API: $error")
            false
        } catch (error: Exception) {
            logMutagen("ошибка: ${error.message ?: error.javaClass.simpleName}")
            false
        }
        try {
            if (!crafted) delay(60_000)
            else if (settings.delayMax > 0) extraDelay(settings.delayMin, settings.delayMax, stopped)
            else delay(3_000)
        } catch (_: Stopped) {
            break
        }
    }
}

fun runMutagens(api: GameApi, targets: Map<String, Int>, stopped: () -> Boolean): Boolean {
    if (targets.isEmpty()) return false
    for (type in listOf("I", "A", "X", "F", "S", "Z", "W")) {
        if (stopped()) throw Stopped()
        val target = targets[type] ?: continue
        if (target < 2) continue
        val state = api.obj("GET", "/api/mutagens/state", query = "type=$type")
        val rows = state.optJSONArray("mutagens") ?: JSONArray()
        val byLevel = mutableMapOf<Int, JSONObject>()
        for (i in 0 until rows.length()) {
            val item = rows.optJSONObject(i) ?: continue
            if (item.optString("rank").equals("special", true)) continue
            val level = item.n("level") ?: continue
            if (level <= 20) byLevel[level] = item
        }
        for (level in 2..target) {
            val source = byLevel[level - 1] ?: continue
            val recipe = source.n("craftRecipeId") ?: continue
            val qty = source.n("quantity") ?: 0
            if (qty < 50) continue
            val result = api.obj(
                "POST",
                "/api/mutagens/craft",
                JSONObject().put("recipeId", recipe).put("craftCount", 10).put("operationId", op()),
            )
            if (result.opt("success") == false) {
                logMutagen("Катализатор $type-$level не скрафтился")
                return false
            }
            logMutagen("Катализатор $type: +${result.n("craftedQuantity") ?: 10} уровня $level")
            return true
        }
    }
    return false
}
