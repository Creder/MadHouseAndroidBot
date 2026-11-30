package madhouse.bot.engine.game

import madhouse.bot.data.StatUpgradeSettings
import org.json.JSONObject
import java.io.File

fun runCharacterStats(api: GameApi, config: StatUpgradeSettings, progressFile: File, stopped: () -> Boolean) {
    if (!config.madness && !config.aggression && !config.rage) return
    val queue = buildList {
        if (config.madness) add("madness")
        if (config.aggression) add("aggression")
        if (config.rage) add("rage")
    }
    logGear("Прокачка статов: ${queue.joinToString(", ")}")
    var progress = JSONObject()
    for (stat in queue) {
        if (stopped()) throw Stopped()
        var remaining: Int? = null
        while (true) {
            if (stopped()) throw Stopped()
            sleepMs(2_000, stopped)
            val body = JSONObject().put("stat", stat).put("amount", 1).put("operationId", op())
            val result = try {
                api.obj("POST", "/api/character-stats/upgrade", body)
            } catch (error: ApiError) {
                if (error.status == 429) {
                    val wait = ((error.payload as? JSONObject)?.optDouble("retryAfterSeconds", 5.0) ?: 5.0) * 1000
                    logGear("Статы: лимит запросов, жду ${wait.toLong() / 1000} с")
                    sleepMs(wait.toLong().coerceAtLeast(2_000), stopped)
                    continue
                }
                logGear("Статы ($stat): $error")
                break
            }
            if (result.optString("error") == "rate_limit_exceeded") {
                val wait = result.optDouble("retryAfterSeconds", 5.0) * 1000
                sleepMs(wait.toLong().coerceAtLeast(2_000), stopped)
                continue
            }
            if (result.opt("success") == false) {
                logGear("Статы ($stat): ${result.optString("error", "ошибка")}")
                break
            }
            val upgrade = result.optJSONObject("characterStatsUpgrade")
            val slot = upgrade?.optJSONObject(stat)
            val dailyRemaining = slot?.optInt("dailyRemaining", 0) ?: 0
            val dailyLimit = slot?.optInt("dailyLimit", 0) ?: 0
            val dailyUsed = slot?.optInt("dailyUsed", 0) ?: 0
            remaining = dailyRemaining
            progress = progressOf(upgrade)
            writeProgress(progressFile, progress)
            logGear("Статы $stat: $dailyUsed/$dailyLimit (осталось $dailyRemaining)")
            if (dailyRemaining <= 0) break
        }
    }
}

fun saveStatUpgradeSnapshot(upgrade: JSONObject?, file: File) {
    writeProgress(file, progressOf(upgrade))
}

fun parseStatProgressFromMe(me: JSONObject): JSONObject? {
    val direct = me.optJSONObject("characterStatsUpgrade")
    if (direct != null) return progressOf(direct)
    val player = me.optJSONObject("player")?.optJSONObject("characterStatsUpgrade")
    return if (player != null) progressOf(player) else null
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
    file.parentFile?.mkdirs()
    file.writeText(root.toString(2) + "\n")
}