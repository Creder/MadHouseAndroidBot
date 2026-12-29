package madhouse.bot.event

import org.json.JSONObject

data class EventBonusRule(
    val type: String,
    val name: String,
    val amount: Int,
)

data class EventSetPieceRow(
    val id: String,
    val name: String,
    val unlocked: Boolean,
)

data class EventSnapshot(
    val loaded: Boolean = false,
    val eventId: String = "",
    val active: Boolean = false,
    val bossName: String = "Санта",
    val evil: Boolean = false,
    val flakes: Int = 0,
    val bonusDropsToday: Int = 0,
    val bonusDropsLimit: Int = 15,
    val bonusChancePercent: Int = 5,
    val bonusResetsAt: String = "",
    val bonusRules: List<EventBonusRule> = emptyList(),
    val bonusCounts: Map<String, Int> = emptyMap(),
    val setPieces: List<EventSetPieceRow> = emptyList(),
    val bossHealth: Long = 0,
    val bossMaxHealth: Long = 0,
    val playerHealth: Long = 0,
    val playerMaxHealth: Long = 0,
    val participantCount: Int = 0,
    val fightId: String = "",
    val fightStatus: String = "",
    val floorBattleActive: Boolean = false,
    val surrendered: Boolean = false,
    val heal10: Int = 0,
    val healFull: Int = 0,
    val giftLoaded: Boolean = false,
    val giftStatus: String = "",
    val eventDollar: Int = 0,
    val giftFree: Int = 0,
    val giftCostFlakes: Int = 100,
    val giftCostDollar: Int = 10,
    val giftCostFree: Int = 1,
    val giftWon: Map<String, Int> = emptyMap(),
    val error: String = "",
)

fun parseEventCurrent(payload: JSONObject): Pair<String, EventSnapshot> {
    val event = payload.optJSONObject("event")
    if (event == null) {
        val reason = payload.optString("error").ifBlank { "Сейчас нет активного эвента" }
        return "" to EventSnapshot(loaded = true, error = reason)
    }
    when (event.optString("status")) {
        "closed", "ended" -> return "" to EventSnapshot(loaded = true, error = "Сейчас нет активного эвента")
    }
    val eventId = event.optString("eventId").trim()
    if (eventId.isBlank()) {
        return "" to EventSnapshot(loaded = true, error = "Сервер не вернул id эвента")
    }
    val balances = event.optJSONObject("balances")
    val fight = event.optJSONObject("activeFight")
    val fightId = fight?.optString("fightId").orEmpty().ifBlank { event.optString("activeFightId") }
    return eventId to EventSnapshot(
        loaded = true,
        eventId = eventId,
        active = event.optString("status") == "active",
        flakes = balances?.optInt("flakes", 0) ?: 0,
        fightId = fightId,
        fightStatus = fight?.optString("status").orEmpty(),
        bossHealth = fight?.optLong("bossHealth", 0L) ?: 0L,
        bossMaxHealth = fight?.optLong("bossMaxHealth", 0L) ?: 0L,
        playerHealth = fight?.optLong("playerHealth", 0L) ?: 0L,
        playerMaxHealth = fight?.optLong("maxHealth", 0L) ?: 0L,
        participantCount = fight?.optInt("participantCount", 0) ?: 0,
        evil = fight?.optBoolean("evil") ?: false,
    )
}