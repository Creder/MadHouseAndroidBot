package madhouse.bot.engine.domain

import kotlinx.coroutines.flow.StateFlow
import madhouse.bot.engine.EngineRuntime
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

/** Фасад к [EngineRuntime.player]. */
object PlayerBoard {
    val card: StateFlow<PlayerCard> get() = EngineRuntime.player.card

    fun publish(next: PlayerCard) = EngineRuntime.player.publish(next)

    fun noteCombatRating(value: Long) = EngineRuntime.player.noteCombatRating(value)

    fun noteFight(payload: JSONObject) = EngineRuntime.player.noteFight(payload)

    fun noteLevel(level: Long) = EngineRuntime.player.noteLevel(level)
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
