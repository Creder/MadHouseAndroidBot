package madhouse.bot.engine.domain

import madhouse.bot.engine.network.op
import madhouse.bot.engine.network.obj

import madhouse.bot.engine.network.ApiError
import madhouse.bot.engine.network.Stopped

import madhouse.bot.engine.network.GameApi

import madhouse.bot.data.JsonFiles
import madhouse.bot.data.StatUpgradeSettings
import org.json.JSONObject
import java.io.File
import java.time.LocalDate

/** Лимиты и прокачка — раз в календарные сутки: при старте движка и после полуночи (локальное время). */
fun ensureDailyCharacterStats(
    api: GameApi,
    config: StatUpgradeSettings,
    progressFile: File,
    stopped: () -> Boolean,
    dayTracker: () -> LocalDate?,
    onDayTracked: (LocalDate) -> Unit,
) {
    if (!config.madness && !config.aggression && !config.rage) return
    val today = LocalDate.now()
    if (dayTracker() == today) return
    refreshStatProgressFromMe(api, progressFile)
    runCharacterStats(api, config, progressFile, stopped)
    onDayTracked(today)
}

fun refreshStatProgressFromMe(api: GameApi, progressFile: File) {
    try {
        val me = api.obj("GET", "/api/me")
        val snapshot = parseStatProgressFromMe(me) ?: return
        writeProgress(progressFile, snapshot)
    } catch (_: Exception) {
        // Следующий upgrade или UI обновят файл при удачном ответе.
    }
}

fun runCharacterStats(
    api: GameApi,
    config: StatUpgradeSettings,
    progressFile: File,
    stopped: () -> Boolean
) {
    if (!config.madness && !config.aggression && !config.rage) return
    val queue = buildList {
        if (config.madness) add("madness")
        if (config.aggression) add("aggression")
        if (config.rage) add("rage")
    }
    val pending = queue.filter { stat ->
        val remaining = readDailyRemaining(progressFile, stat)
        remaining == null || remaining > 0
    }
    if (pending.isEmpty()) {
        logStat("Прокачка статов: дневной лимит по всем включённым статам")
        return
    }
    setEngineActivity("Прокачка статов")
    logStat("Прокачка статов: ${pending.joinToString(", ")}")
    var progress = readProgressRoot(progressFile)
    for (stat in pending) {
        if (stopped()) throw Stopped()
        var remaining = readDailyRemaining(progressFile, stat)
        if (remaining != null && remaining <= 0) {
            logStat("Статы $stat: дневной лимит исчерпан")
            continue
        }
        statLoop@ while (true) {
            if (stopped()) throw Stopped()
            remaining = readDailyRemaining(progressFile, stat)
            if (remaining != null && remaining <= 0) {
                logStat("Статы $stat: дневной лимит исчерпан")
                break
            }
            sleepMs(2_000, stopped)
            val body = JSONObject().put("stat", stat).put("amount", 1).put("operationId", op())
            val result = try {
                api.obj("POST", "/api/character-stats/upgrade", body)
            } catch (error: ApiError) {
                when (error.status) {
                    429 -> {
                        val wait =
                            ((error.payload as? JSONObject)?.optDouble("retryAfterSeconds", 5.0)
                                ?: 5.0) * 1000
                        logStat("Статы: лимит запросов, жду ${wait.toLong() / 1000} с")
                        sleepMs(wait.toLong().coerceAtLeast(2_000), stopped)
                        continue@statLoop
                    }

                    409 -> {
                        progress =
                            markStatDailyExhausted(progress, progressFile, stat, error.payload)
                        logStat("Статы $stat: дневной лимит (409)")
                        break@statLoop
                    }

                    else -> {
                        if (isDailyLimitPayload(error.payload)) {
                            progress =
                                markStatDailyExhausted(progress, progressFile, stat, error.payload)
                            logStat("Статы $stat: дневной лимит")
                            break@statLoop
                        }
                        logStat("Статы ($stat): $error")
                        break@statLoop
                    }
                }
            }
            if (result.optString("error") == "rate_limit_exceeded") {
                val wait = result.optDouble("retryAfterSeconds", 5.0) * 1000
                sleepMs(wait.toLong().coerceAtLeast(2_000), stopped)
                continue@statLoop
            }
            val errorText = result.optString("error").lowercase()
            if (result.opt("success") == false) {
                if (errorText.contains("daily") && errorText.contains("limit")) {
                    progress = markStatDailyExhausted(progress, progressFile, stat, result)
                    logStat("Статы $stat: дневной лимит")
                } else {
                    logStat("Статы ($stat): ${result.optString("error", "ошибка")}")
                }
                break@statLoop
            }
            val upgrade = result.optJSONObject("characterStatsUpgrade")
            if (upgrade != null) {
                progress = progressOf(upgrade)
                writeProgress(progressFile, progress)
            }
            val slot = upgrade?.optJSONObject(stat)
            val dailyRemaining = slot?.optInt("dailyRemaining", -1) ?: -1
            val dailyLimit = slot?.optInt("dailyLimit", 0) ?: 0
            val dailyUsed = slot?.optInt("dailyUsed", 0) ?: 0
            if (dailyRemaining >= 0) {
                logStat("Статы $stat: $dailyUsed/$dailyLimit (осталось $dailyRemaining)")
                if (dailyRemaining <= 0) break@statLoop
            } else if (upgrade == null) {
                logStat("Статы ($stat): нет данных лимита в ответе, останавливаюсь")
                break@statLoop
            }
        }
    }
}

fun parseStatProgressFromMe(me: JSONObject): JSONObject? {
    val direct = me.optJSONObject("characterStatsUpgrade")
    if (direct != null) return progressOf(direct)
    val player = me.optJSONObject("player")?.optJSONObject("characterStatsUpgrade")
    return if (player != null) progressOf(player) else null
}

private fun readProgressRoot(file: File): JSONObject {
    if (!file.isFile) return JSONObject()
    return try {
        JSONObject(file.readText(Charsets.UTF_8))
    } catch (_: Exception) {
        JSONObject()
    }
}

private fun readDailyRemaining(file: File, stat: String): Int? {
    val slot = readProgressRoot(file).optJSONObject(stat) ?: return null
    if (!slot.has("remaining")) return null
    return slot.optInt("remaining", 0)
}

private fun isDailyLimitPayload(payload: Any?): Boolean {
    val text = when (payload) {
        is JSONObject -> payload.optString("error").ifBlank { payload.toString() }
        else -> payload?.toString().orEmpty()
    }.lowercase()
    return text.contains("daily") && text.contains("limit")
}

private fun markStatDailyExhausted(
    progress: JSONObject,
    file: File,
    stat: String,
    payload: Any?,
): JSONObject {
    val upgrade = (payload as? JSONObject)?.optJSONObject("characterStatsUpgrade")
    val next = if (upgrade != null) {
        progressOf(upgrade)
    } else {
        val slot = progress.optJSONObject(stat) ?: JSONObject()
        val limit = slot.optInt("limit", 0)
        val used = slot.optInt("used", 0)
        val filled = JSONObject()
            .put(
                "used",
                when {
                    limit > 0 -> limit
                    used > 0 -> used
                    else -> 0
                },
            )
            .put("limit", limit)
            .put("remaining", 0)
        val merged = JSONObject(progress.toString())
        merged.put(stat, filled)
        merged
    }
    writeProgress(file, next)
    return next
}

private fun progressOf(upgrade: JSONObject?): JSONObject {
    val root = JSONObject()
    if (upgrade == null) return root
    for (stat in listOf("madness", "aggression", "rage")) {
        val slot = upgrade.optJSONObject(stat) ?: continue
        root.put(
            stat,
            JSONObject()
                .put("used", slot.optInt("dailyUsed", 0))
                .put("limit", slot.optInt("dailyLimit", 0))
                .put("remaining", slot.optInt("dailyRemaining", 0)),
        )
    }
    return root
}

private fun writeProgress(file: File, root: JSONObject) {
    JsonFiles.writeJson(file, root)
}