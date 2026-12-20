package madhouse.bot.data

data class CatalystUse(
    val label: String,
    val count: Int,
)

data class BloodSetStat(
    val name: String,
    val owned: Int,
    val total: Int,
)

data class GameStats(
    val loaded: Boolean = false,
    val purchasedClothing: Int = 0,
    val ownedClothing: Int = 0,
    val catalysts: List<CatalystUse> = emptyList(),
    val enhancedClothing: Int = 0,
    val bottlesOpened: Int? = null,
    val bottlesHeld: Int = 0,
    val piecesOwned: Int = 0,
    val piecesLeft: Int = 0,
    val dropChance: String = "",
    val sets: List<BloodSetStat> = emptyList(),
    val error: String = "",
)
