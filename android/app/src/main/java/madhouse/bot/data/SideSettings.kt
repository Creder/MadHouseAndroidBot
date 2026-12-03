package madhouse.bot.data

val defaultDiceCombos = listOf("44", "444", "555", "666")
val defaultPokerCombos = listOf("four_of_a_kind", "straight_flush", "royal_flush")

data class DiceSettings(
    val enabled: Boolean = false,
    val freePlay: Boolean = true,
    val paidPlay: Boolean = false,
    val paidCount: Int = 0,
    val priorityCombos: Set<String> = defaultDiceCombos.toSet(),
)

data class PokerSettings(
    val enabled: Boolean = false,
    val paidCount: Int = 0,
    val priorityCombos: Set<String> = defaultPokerCombos.toSet(),
)

data class StatUpgradeSettings(
    val madness: Boolean = true,
    val aggression: Boolean = true,
    val rage: Boolean = false,
)

data class StatUpgradeProgress(
    val madnessUsed: Int = 0,
    val madnessLimit: Int = 0,
    val madnessRemaining: Int = 0,
    val aggressionUsed: Int = 0,
    val aggressionLimit: Int = 0,
    val aggressionRemaining: Int = 0,
    val rageUsed: Int = 0,
    val rageLimit: Int = 0,
    val rageRemaining: Int = 0,
)

fun statProgressLabel(used: Int, limit: Int, remaining: Int): String = when {
    limit > 0 -> "$used / $limit"
    remaining > 0 -> "$used / ${used + remaining}"
    used > 0 -> "$used"
    else -> "—"
}

data class PvpSettings(
    val enabled: Boolean = false,
    val buyEnergyPills: Boolean = true,
    val buyMedkits: Boolean = true,
    val maxRefreshes: Int = 5,
)

data class PvpEnergy(
    val current: Int,
    val max: Int,
)

data class SessionDropEntry(
    val bossName: String,
    val text: String,
)