package madhouse.bot.event.ny2027

import madhouse.bot.event.EventBonusRule
import madhouse.bot.event.EventSetPieceRow
import madhouse.bot.event.EventSnapshot
import org.json.JSONObject
import java.io.File

internal fun EventSnapshot.withSantaDossier(santa: JSONObject): EventSnapshot {
    val balances = santa.optJSONObject("balances")
    val activeFight = santa.optJSONObject("activeFight")
    val counts = activeFight?.optJSONObject("counts")
    val rules = santa.optJSONObject("rewardRules")
    return copy(
        loaded = true,
        eventId = santa.optString("eventId").ifBlank { eventId },
        active = true,
        evil = santa.optBoolean("evil"),
        flakes = balances?.optInt("flakes", flakes) ?: flakes,
        bonusDropsToday = santa.optInt("bonusDrops", bonusDropsToday),
        bonusDropsLimit = rules?.optInt("dailyBonusLimit", bonusDropsLimit) ?: bonusDropsLimit,
        bonusChancePercent = rules?.optInt("bonusChance", bonusChancePercent) ?: bonusChancePercent,
        bonusResetsAt = santa.optString("resetsAt").ifBlank { bonusResetsAt },
        bonusRules = parseNy2027BonusRules(rules).ifEmpty { bonusRules },
        setPieces = parseNy2027SetPieces(santa).ifEmpty { setPieces },
        bossHealth = santa.optLong("bossHealth", bossHealth),
        bossMaxHealth = santa.optLong("bossMaxHealth", bossMaxHealth),
        participantCount = santa.optInt("participantCount", participantCount),
        floorBattleActive = santa.optBoolean("floorBattleActive"),
        surrendered = santa.optBoolean("surrendered"),
        fightId = activeFight?.optString("fightId").orEmpty().ifBlank { fightId },
        fightStatus = activeFight?.optString("status").orEmpty().ifBlank { fightStatus },
        playerHealth = activeFight?.optLong("playerHealth", playerHealth) ?: playerHealth,
        playerMaxHealth = activeFight?.optLong("maxHealth", playerMaxHealth) ?: playerMaxHealth,
        heal10 = counts?.optInt("heal_10", heal10) ?: heal10,
        healFull = counts?.optInt("heal_full", healFull) ?: healFull,
        error = "",
    )
}

internal fun EventSnapshot.withSantaFight(fight: JSONObject): EventSnapshot {
    val counts = fight.optJSONObject("counts")
    val balances = fight.optJSONObject("balances")
    return copy(
        loaded = true,
        evil = fight.optBoolean("evil", evil),
        flakes = if (balances != null) balances.optInt("flakes", flakes) else flakes,
        bossHealth = fight.optLong("bossHealth", bossHealth),
        bossMaxHealth = fight.optLong("bossMaxHealth", bossMaxHealth),
        playerHealth = fight.optLong("playerHealth", playerHealth),
        playerMaxHealth = fight.optLong("maxHealth", playerMaxHealth),
        participantCount = fight.optInt("participantCount", participantCount),
        fightId = fight.optString("fightId").ifBlank { fightId },
        fightStatus = fight.optString("status").ifBlank { fightStatus },
        heal10 = counts?.optInt("heal_10", heal10) ?: heal10,
        healFull = counts?.optInt("heal_full", healFull) ?: healFull,
        error = "",
    )
}

internal fun EventSnapshot.withNy2027BonusProgress(filesDir: File): EventSnapshot {
    if (bonusResetsAt.isBlank()) return this
    return copy(bonusCounts = Ny2027Progress.loadCounts(filesDir, bonusResetsAt))
}

fun ny2027BossTitle(evil: Boolean): String = if (evil) "Санта · злой" else "Санта"

fun ny2027RewardLine(receipt: JSONObject): String {
    val parts = mutableListOf<String>()
    val gold = receipt.optInt("gold", 0)
    val pills = receipt.optInt("pills", 0)
    val flakes = receipt.optInt("flakes", 0)
    if (gold > 0) parts += "золото $gold"
    if (pills > 0) parts += "пилюли $pills"
    if (flakes > 0) {
        val win = receipt.optInt("winFlakes", 0)
        val damage = receipt.optInt("damageFlakes", 0)
        parts += if (win > 0 || damage > 0) {
            "снежинки $flakes (победа $win + урон $damage)"
        } else {
            "снежинки $flakes"
        }
    }
    val bonus = receipt.optJSONArray("bonus")
    if (bonus != null) {
        for (index in 0 until bonus.length()) {
            val row = bonus.optJSONObject(index) ?: continue
            val name = row.optString("name").ifBlank { row.optString("type") }
            val amount = row.optInt("amount", 0)
            if (name.isNotBlank()) parts += if (amount > 0) "$name $amount" else name
        }
    }
    val piece = receipt.optJSONObject("piece")
    val pieceName = piece?.optString("name").orEmpty()
    if (pieceName.isNotBlank()) parts += pieceName
    return if (parts.isEmpty()) "награда пустая" else parts.joinToString(", ")
}

private fun parseNy2027BonusRules(rules: JSONObject?): List<EventBonusRule> {
    val list = rules?.optJSONArray("bonus") ?: return emptyList()
    val rows = mutableListOf<EventBonusRule>()
    for (index in 0 until list.length()) {
        val row = list.optJSONObject(index) ?: continue
        val type = row.optString("type").trim()
        if (type.isBlank()) continue
        rows += EventBonusRule(
            type = type,
            name = row.optString("name").ifBlank { type },
            amount = row.optInt("amount", 1).coerceAtLeast(1),
        )
    }
    return rows
}

private fun parseNy2027SetPieces(santa: JSONObject): List<EventSetPieceRow> {
    val list = santa.optJSONArray("setPieces") ?: return emptyList()
    val rows = mutableListOf<EventSetPieceRow>()
    for (index in 0 until list.length()) {
        val row = list.optJSONObject(index) ?: continue
        val id = row.optString("id").trim()
        val name = row.optString("name").trim()
        if (id.isBlank() || name.isBlank()) continue
        rows += EventSetPieceRow(id = id, name = name, unlocked = row.optBoolean("unlockedByBoss"))
    }
    return rows
}