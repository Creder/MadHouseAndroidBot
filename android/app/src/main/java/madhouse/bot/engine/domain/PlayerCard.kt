package madhouse.bot.engine.domain

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONObject

data class PlayerCard(
    val nickname: String = "",
    val level: Long? = null,
    val currentExp: Long? = null,
    val expToNext: Long? = null,
    val energy: Long? = null,
    val energyMax: Long? = null,
    val gold: Long? = null,
    val pills: Long? = null,
    val bucks: Long? = null,
    val combatRating: Long? = null,
    val stats: List<Pair<String, Long>> = emptyList(),
    val message: String? = null,
)

object PlayerBoard {
    private val _card = MutableStateFlow(PlayerCard())
    val card: StateFlow<PlayerCard> = _card.asStateFlow()

    fun publish(next: PlayerCard) {
        synchronized(this) {
            val prev = _card.value
            _card.value = next.copy(
                level = next.level ?: prev.level,
                currentExp = next.currentExp ?: prev.currentExp,
                expToNext = next.expToNext ?: prev.expToNext,
                nickname = next.nickname.ifBlank { prev.nickname },
                energy = next.energy ?: prev.energy,
                energyMax = next.energyMax ?: prev.energyMax,
                gold = next.gold ?: prev.gold,
                pills = next.pills ?: prev.pills,
                bucks = next.bucks ?: prev.bucks,
                combatRating = next.combatRating ?: prev.combatRating,
                stats = next.stats.ifEmpty { prev.stats },
            )
        }
    }

    fun noteCombatRating(value: Long) {
        if (value <= 0) return
        synchronized(this) {
            _card.value = _card.value.copy(combatRating = value, message = null)
        }
    }

    /** Level and current XP arrive on boss.room.settled, next to wallet. /api/me does not have them. */
    fun noteFight(payload: JSONObject) {
        val exp = payload.optJSONObject("exp")
        val wallet = payload.optJSONObject("wallet")
            ?: payload.optJSONObject("reward")?.optJSONObject("wallet")
        synchronized(this) {
            val cur = _card.value
            _card.value = cur.copy(
                level = exp?.long("level") ?: cur.level,
                currentExp = exp?.long("currentExp") ?: cur.currentExp,
                expToNext = exp?.long("expToNextLevel") ?: cur.expToNext,
                gold = wallet?.long("gold") ?: cur.gold,
                pills = wallet?.long("pills") ?: cur.pills,
                bucks = wallet?.long("dollar") ?: cur.bucks,
                message = null,
            )
        }
    }

    fun noteLevel(level: Long) {
        if (level <= 0) return
        synchronized(this) {
            val cur = _card.value
            if (cur.level != null && cur.level >= level) return
            _card.value = cur.copy(level = level, message = null)
        }
    }
}

fun readPlayer(me: JSONObject): PlayerCard {
    val player = me.optJSONObject("player")
    val sheet = when {
        me.optJSONObject("wallet") != null || me.optJSONObject("characterStats") != null -> me
        player != null -> player
        else -> me
    }
    val exp = me.optJSONObject("exp") ?: player?.optJSONObject("exp")
    val energy = me.optJSONObject("energy") ?: player?.optJSONObject("energy")
    val wallet = sheet.optJSONObject("wallet")
    val stats = sheet.optJSONObject("characterStats")
    return PlayerCard(
        nickname = me.optString("nickname").ifBlank { player?.optString("nickname").orEmpty() }
            .ifBlank { me.optString("username") },
        level = stats?.long("level") ?: exp?.long("level") ?: sheet.long("level") ?: me.long("level"),
        currentExp = exp?.long("currentExp"),
        expToNext = exp?.long("expToNextLevel"),
        energy = energy?.long("current"),
        energyMax = energy?.long("max"),
        gold = wallet?.long("gold"),
        pills = wallet?.long("pills"),
        bucks = wallet?.long("dollar"),
        combatRating = sheet.long("combatRating") ?: player?.long("combatRating"),
        stats = statLines(stats),
    )
}

private val statOrder = listOf(
    "madness" to "Безумие",
    "aggression" to "Агрессия",
    "rage" to "Ярость",
    "maxHealth" to "Здоровье",
    "baseDamage" to "Урон",
    "critChancePercent" to "Крит, %",
)

private fun statLines(stats: JSONObject?): List<Pair<String, Long>> {
    if (stats == null) return emptyList()
    return statOrder.mapNotNull { (key, label) ->
        val value = statNumber(stats, key) ?: return@mapNotNull null
        label to value
    }
}

private fun statNumber(stats: JSONObject, key: String): Long? {
    if (!stats.has(key) || stats.isNull(key)) return null
    val raw = stats.opt(key)
    return when (raw) {
        is JSONObject -> raw.long("total") ?: raw.long("value")
        else -> stats.long(key)
    }
}

private fun JSONObject.long(key: String): Long? {
    if (!has(key) || isNull(key)) return null
    return when (val value = opt(key)) {
        is Int -> value.toLong()
        is Long -> value
        is Double -> value.toLong()
        is String -> value.toLongOrNull()
        else -> null
    }
}
