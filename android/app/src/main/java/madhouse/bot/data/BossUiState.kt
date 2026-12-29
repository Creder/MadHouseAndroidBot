package madhouse.bot.data

import madhouse.bot.event.EventFightSettings

/**
 * Снимок данных store после группировки для UI (один источник правды во ViewModel).
 */
data class BossUiState(
    val floors: List<FloorGroup> = emptyList(),
    val works: List<WorkFloor> = emptyList(),
    val stashSets: List<StashSet> = emptyList(),
    val stashLinks: List<BossStashLink> = emptyList(),
    val mutagensEnabled: Boolean = false,
    val mutagenTargets: Map<String, Int> = emptyMap(),
    val gear: List<GearItem> = emptyList(),
    val upgradeWeaponCurrency: String = "gold",
    val upgradePetCurrency: String = "gold",
    val diceSettings: DiceSettings = DiceSettings(),
    val pokerSettings: PokerSettings = PokerSettings(),
    val statUpgrades: StatUpgradeSettings = StatUpgradeSettings(),
    val statProgress: StatUpgradeProgress = StatUpgradeProgress(),
    val pvpSettings: PvpSettings = PvpSettings(),
    val hospitalCraft: HospitalCraftSettings = HospitalCraftSettings(),
    val eventFight: EventFightSettings = EventFightSettings(),
    val settings: GlobalSettings = GlobalSettings(),
    val message: String? = null,
    val setup: SetupSnapshot = SetupSnapshot(),
)