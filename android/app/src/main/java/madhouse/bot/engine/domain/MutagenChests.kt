package madhouse.bot.engine.domain

import madhouse.bot.data.ChestOrnamentPiece
import madhouse.bot.data.MutagenChestCard
import madhouse.bot.data.formatChestDuration
import madhouse.bot.data.formatChestRemain
import madhouse.bot.data.chestReadyAtMillis
import madhouse.bot.engine.EngineRuntime
import madhouse.bot.engine.network.ApiError
import madhouse.bot.engine.network.GameApi
import madhouse.bot.engine.network.Stopped
import madhouse.bot.engine.network.op
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import org.json.JSONArray
import org.json.JSONObject

fun loadMutagenChests(api: GameApi): List<MutagenChestCard> =
    parseChestCategories(api.obj("GET", "/api/mutagens/chests/state").optJSONArray("categories"))

/**
 * Отдельный от боёв цикл: свой клиент и свои паузы.
 * Готовый ящик забирается, следующий сразу ставится на открытие.
 * Ускорение и платный слот не покупаются.
 */
suspend fun runMutagenChestLoop(
    token: String,
    renew: () -> String,
    stopped: () -> Boolean,
) {
    val api = GameApi(token, renew, stopped)
    while (currentCoroutineContext().isActive && !stopped()) {
        try {
            runMutagenChests(api, stopped)
        } catch (_: Stopped) {
            break
        } catch (error: ApiError) {
            logMutagen("Ящики: $error")
        } catch (error: Exception) {
            logMutagen("Ящики: ${error.message ?: error.javaClass.simpleName}")
        }
        delay(chestPollDelay())
    }
}

/** Забрать готовый ящик и поставить следующий на открытие. */
fun runMutagenChests(api: GameApi, stopped: () -> Boolean) {
    val root = try {
        api.obj("GET", "/api/mutagens/chests/state")
    } catch (error: ApiError) {
        logMutagen("Ящики: $error")
        return
    }
    val categories = root.optJSONArray("categories") ?: JSONArray()
    val settled = JSONArray()
    for (index in 0 until categories.length()) {
        if (stopped()) throw Stopped()
        val category = categories.optJSONObject(index) ?: continue
        settled.put(settleChest(api, category))
    }
    EngineRuntime.chests.publish(parseChestCategories(settled))
}

/** Пока ящик открывается — спим до готовности, но не дольше минуты, чтобы подхватить новые. */
private fun chestPollDelay(): Long {
    val now = System.currentTimeMillis()
    val cards = EngineRuntime.chests.cards.value
    val due = cards.any { card ->
        val readyAt = chestReadyAtMillis(card.readyAtUtc)
        card.serverReady || (readyAt != null && readyAt <= now)
    }
    if (due) return 15_000L
    val soonest = cards.mapNotNull { chestReadyAtMillis(it.readyAtUtc) }
        .filter { it > now }
        .minOrNull()
        ?: return 60_000L
    return (soonest - now + 1_500L).coerceIn(5_000L, 60_000L)
}

private fun settleChest(api: GameApi, category: JSONObject): JSONObject {
    var current = category
    val type = current.optString("type")
    if (type.isBlank()) return current
    if (readyToClaim(current)) {
        val claimed = postChest(api, "/api/mutagens/chests/openings/claim", type) ?: return current
        logChestClaim(type, claimed)
        current = claimed.optJSONObject("category") ?: current
    }
    if (
        current.optJSONObject("opening") == null &&
        current.optInt("chestQuantity", 0) > 0 &&
        current.optBoolean("slotUnlocked")
    ) {
        val started = postChest(api, "/api/mutagens/chests/openings/start", type) ?: return current
        val next = started.optJSONObject("category") ?: current
        logChestStart(type, next)
        current = next
    }
    return current
}

private fun postChest(api: GameApi, path: String, type: String): JSONObject? {
    val result = try {
        api.obj(
            "POST",
            path,
            JSONObject().put("type", type).put("operationId", op("chest")),
        )
    } catch (error: ApiError) {
        logMutagen("Ящик $type: $error")
        return null
    }
    if (result.opt("success") == false) {
        logMutagen("Ящик $type: ${result.optString("error").ifBlank { "запрос не прошёл" }}")
        return null
    }
    return result
}

private fun readyToClaim(category: JSONObject): Boolean {
    val opening = category.optJSONObject("opening") ?: return false
    if (opening.optBoolean("canClaim") || opening.optBoolean("isReady")) return true
    val readyAt = parseUtc(opening.optString("readyAtUtc")) ?: return false
    return readyAt <= System.currentTimeMillis()
}

private fun logChestStart(type: String, category: JSONObject) {
    val readyAt = parseUtc(category.optJSONObject("opening")?.optString("readyAtUtc"))
    val left = if (readyAt != null) {
        formatChestRemain(readyAt - System.currentTimeMillis())
    } else {
        formatChestDuration(category.optInt("openDurationSeconds", 0))
    }
    logMutagen("Ящик $type поставлен на открытие, готово через $left")
}

private fun logChestClaim(type: String, payload: JSONObject) {
    val rewards = payload.optJSONArray("rewards") ?: JSONArray()
    val counts = linkedMapOf<String, Int>()
    for (index in 0 until rewards.length()) {
        val item = rewards.optJSONObject(index) ?: continue
        val name = item.optString("name").ifBlank { "катализатор" }
        val qty = item.optInt("quantityAwarded", 1).coerceAtLeast(1)
        counts[name] = (counts[name] ?: 0) + qty
    }
    val parts = counts.map { (name, qty) -> if (qty > 1) "$name ×$qty" else name }.toMutableList()
    describeOrnamentUnlock(payload.opt("ornamentUnlock"))?.let { parts.add(it) }
    val detail = parts.joinToString(", ").ifBlank { "пусто" }
    logMutagen("Ящик $type: $detail")
}

private fun describeOrnamentUnlock(value: Any?): String? {
    val piece = value as? JSONObject ?: return null
    if (piece.length() == 0) return null
    val zone = piece.optInt("zoneId", 0)
    val name = piece.optString("name").ifBlank { piece.optString("setName") }
    return when {
        zone > 0 && name.isNotBlank() -> "орнамент $name, зона $zone"
        zone > 0 -> "орнамент, зона $zone"
        name.isNotBlank() -> "орнамент $name"
        else -> "орнамент"
    }
}

private fun parseChestCategories(categories: JSONArray?): List<MutagenChestCard> {
    if (categories == null) return emptyList()
    return buildList {
        for (index in 0 until categories.length()) {
            val category = categories.optJSONObject(index) ?: continue
            val type = category.optString("type")
            if (type.isBlank()) continue
            val set = category.optJSONObject("ornamentSet")
            val opening = category.optJSONObject("opening")
            val ornaments = set?.optJSONArray("ornaments")
            add(
                MutagenChestCard(
                    type = type,
                    name = set?.optString("name").orEmpty().ifBlank { "Сундук $type" },
                    quantity = category.optInt("chestQuantity", 0).coerceAtLeast(0),
                    slotUnlocked = category.optBoolean("slotUnlocked"),
                    unlockCostDollar = category.optInt("unlockCostDollar", 0).coerceAtLeast(0),
                    openDurationSeconds = category.optInt("openDurationSeconds", 0).coerceAtLeast(0),
                    readyAtUtc = opening?.optString("readyAtUtc")?.takeIf { it.isNotBlank() },
                    serverReady = opening?.optBoolean("canClaim") == true || opening?.optBoolean("isReady") == true,
                    ornaments = parseOrnaments(ornaments),
                ),
            )
        }
    }
}

private fun parseOrnaments(rows: JSONArray?): List<ChestOrnamentPiece> {
    if (rows == null) return emptyList()
    return buildList {
        for (index in 0 until rows.length()) {
            val piece = rows.optJSONObject(index) ?: continue
            val zone = piece.optInt("zoneId", 0)
            if (zone <= 0) continue
            add(
                ChestOrnamentPiece(
                    zoneId = zone,
                    owned = piece.optBoolean("owned") || piece.optBoolean("received"),
                ),
            )
        }
    }
}
