package madhouse.bot.data

import org.json.JSONObject
import java.io.File

/** Parsed view of `boss_clicker.json` for UI and engine. */
data class BotConfig(val root: JSONObject) {
    fun engineSettings(): Settings = JsonConfig.parseEngineSettings(root)
    fun globalSettings(): GlobalSettings = JsonConfig.parseGlobalSettings(root)
    fun diceSettings(): DiceSettings = JsonConfig.parseDiceSettings(root)
    fun pokerSettings(): PokerSettings = JsonConfig.parsePokerSettings(root)
    fun statUpgradeSettings(): StatUpgradeSettings = JsonConfig.parseStatUpgrades(root)
    fun pvpSettings(): PvpSettings = JsonConfig.parsePvpSettings(root)

    companion object {
        const val FILE_NAME = "boss_clicker.json"

        fun load(filesDir: File): BotConfig = BotConfig(JsonConfig.readRoot(File(filesDir, FILE_NAME)))

        fun loadOrEmpty(filesDir: File): BotConfig {
            val file = File(filesDir, FILE_NAME)
            val root = if (file.isFile) JsonConfig.readRoot(file) else JSONObject()
            return BotConfig(root)
        }
    }
}

data class Settings(
    val bosses: List<BossPick>,
    val delayMin: Long,
    val delayMax: Long,
    val pollMs: Long,
    val inviteWaitMs: Long,
    val acceptFrom: List<String>,
    val acceptFromInvite: Boolean,
    val useMedkits: Boolean,
    val buyMedkits: Boolean,
    val buyQuantity: Int,
    val medkitType: String,
    val medkitCurrency: String,
    val workIds: List<Int>,
    val weapons: List<Int>,
    val pets: List<Int>,
    val weaponCurrency: String,
    val petCurrency: String,
    val mutagens: Boolean,
    val mutagenTargets: Map<String, Int>,
    val befriend: Boolean,
    val dice: DiceSettings = DiceSettings(),
    val poker: PokerSettings = PokerSettings(),
    val statUpgrades: StatUpgradeSettings = StatUpgradeSettings(),
    val pvp: PvpSettings = PvpSettings(),
    val hospital: HospitalCraftSettings = HospitalCraftSettings(),
)

data class BossPick(val name: String, val stop: String, val approach: String, val invite: String)