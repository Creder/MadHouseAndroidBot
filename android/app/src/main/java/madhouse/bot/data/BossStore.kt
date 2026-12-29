package madhouse.bot.data

import android.content.Context
import android.net.Uri
import madhouse.bot.event.EventFightSettings
import madhouse.bot.data.repository.BossDatabaseRepository
import madhouse.bot.data.repository.ConfigRepository
import madhouse.bot.data.repository.LocalJson
import madhouse.bot.data.repository.SetupRepository
import madhouse.bot.data.repository.WorksGearRepository
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

class BossStore(private val context: Context) {
    private val configRepo = ConfigRepository(context.filesDir)
    private val bossDbRepo = BossDatabaseRepository(context.filesDir)
    private val worksGearRepo = WorksGearRepository(context.filesDir)
    private lateinit var setupRepo: SetupRepository

    init {
        setupRepo = SetupRepository(
            context = context,
            configRepo = configRepo,
            bossDbRepo = bossDbRepo,
            worksGearRepo = worksGearRepo,
            afterDataImport = { reload() },
        )
    }

    var rows: List<BossRow> = emptyList()
        private set
    var works: List<WorkRow> = emptyList()
        private set
    var stashSets: List<StashSet> = emptyList()
        private set
    var stashLinks: List<BossStashLink> = emptyList()
        private set
    var mutagensEnabled: Boolean = false
        private set
    var mutagenTargets: Map<String, Int> = emptyMap()
        private set
    var gear: List<GearItem> = emptyList()
        private set
    var upgradeWeaponCurrency: String = "gold"
        private set
    var upgradePetCurrency: String = "gold"
        private set
    var diceSettings: DiceSettings = DiceSettings()
        private set
    var pokerSettings: PokerSettings = PokerSettings()
        private set
    var statUpgrades: StatUpgradeSettings = StatUpgradeSettings()
        private set
    var statProgress: StatUpgradeProgress = StatUpgradeProgress()
        private set
    var pvpSettings: PvpSettings = PvpSettings()
        private set
    var hospitalCraft: HospitalCraftSettings = HospitalCraftSettings()
        private set
    var eventFight: EventFightSettings = EventFightSettings()
        private set
    private var hospitalStamp = -1L
    var settings: GlobalSettings = GlobalSettings()
        private set
    var message: String? = null
        private set

    fun reload() {
        message = null
        ensureBootstrapFiles()
        stashSets = worksGearRepo.loadStash()
        stashLinks = bossDbRepo.readStashLinks()
        val config = configRepo.read()
        hospitalCraft = JsonConfig.parseHospitalCraft(config)
        eventFight = JsonConfig.parseEventSettings(config)
        hospitalStamp = File(context.filesDir, BotConfig.FILE_NAME).lastModified()
        val db = bossDbRepo.read()
        if (config == null && db == null) {
            rows = emptyList()
            settings = GlobalSettings()
            works = worksGearRepo.loadWorks(null)
            applyMutagens(configRepo.parseMutagens(null))
            applyGear(worksGearRepo.loadGear(null, configRepo))
            applySideActivities(configRepo.parseSideActivities(null))
            message = "База пуста — импортируй boss_drops.json в Настройках или отсканируй боссов после импорта."
            return
        }
        settings = config?.let(JsonConfig::parseGlobalSettings) ?: GlobalSettings()
        rows = bossDbRepo.merge(db, config)
        works = worksGearRepo.loadWorks(config)
        applyMutagens(configRepo.parseMutagens(config))
        applyGear(worksGearRepo.loadGear(config, configRepo))
        applySideActivities(configRepo.parseSideActivities(config))
        statProgress = readStatProgress()
        if (rows.isEmpty()) {
            message = "В базе пока нет боссов — импортируй boss_drops.json или выполни скан."
        }
    }

    fun readSetupSnapshot(): SetupSnapshot = setupRepo.readSetupSnapshot()

    fun saveTelegramFields(apiId: String, apiHash: String, phone: String, bot: String): String? =
        setupRepo.saveTelegramFields(apiId, apiHash, phone, bot)

    fun importTelegramJson(uri: Uri): String? = setupRepo.importTelegramJson(uri)

    fun saveTelegramJsonText(text: String): String? = setupRepo.saveTelegramJsonText(text)

    fun saveGameTokenText(text: String): String? = setupRepo.saveGameTokenText(text)

    fun saveInitDataText(text: String): String? = setupRepo.saveInitDataText(text)

    fun importConfigText(text: String): String? = setupRepo.importConfigText(text)

    fun importDatabaseText(text: String): String? = setupRepo.importDatabaseText(text)

    fun importConfig(uri: Uri): String? = setupRepo.importConfig(uri)

    fun importDatabase(uri: Uri): String? = setupRepo.importDatabase(uri)

    fun importWorks(uri: Uri): String? = setupRepo.importWorks(uri)

    fun importToken(uri: Uri): String? = setupRepo.importToken(uri)

    fun refreshProgress(): Boolean {
        val (next, changed) = bossDbRepo.refreshProgress(rows)
        if (changed) rows = next
        return changed
    }

    fun refreshQueue(): Boolean {
        val bosses = configRepo.read()?.optJSONArray("bosses") ?: return false
        val queued = mutableSetOf<String>()
        for (index in 0 until bosses.length()) {
            val name = bosses.optJSONObject(index)?.optString("name")?.trim()?.lowercase().orEmpty()
            if (name.isNotEmpty()) queued.add(name)
        }
        var changed = false
        rows = rows.map { row ->
            val on = row.name.trim().lowercase() in queued
            if (row.enabled == on) row else {
                changed = true
                row.copy(enabled = on)
            }
        }
        return changed
    }

    fun refreshWorks(): Boolean {
        val (next, changed) = worksGearRepo.refreshWorks(works)
        if (changed) works = next
        return changed
    }

    fun refreshStashLinks(): Boolean {
        val fresh = bossDbRepo.readStashLinks()
        if (fresh == stashLinks) return false
        stashLinks = fresh
        return true
    }

    fun setWorkEnabled(id: Int, enabled: Boolean) {
        works = works.map { row -> if (row.id == id) row.copy(enabled = enabled) else row }
        configRepo.writeWorkIds(works.filter { it.enabled }.map { it.id })
    }

    fun setBefriend(value: Boolean) {
        settings = settings.copy(befriend = value)
        configRepo.setBefriend(value)
    }

    fun refreshGear(): Boolean {
        val fresh = worksGearRepo.refreshGear(
            gear,
            configRepo.read(),
            upgradeWeaponCurrency,
            upgradePetCurrency,
        ) ?: return false
        gear = fresh
        return true
    }

    fun setUpgradeCurrency(kind: String, currency: String) {
        val next = normalizeUpgradeCurrency(currency)
        when (kind) {
            "weapon" -> if (upgradeWeaponCurrency == next) return else upgradeWeaponCurrency = next
            "pet" -> if (upgradePetCurrency == next) return else upgradePetCurrency = next
            else -> return
        }
        configRepo.writeUpgradeCurrency(kind, next)
        gear = worksGearRepo.gearFromConfig(configRepo.read(), upgradeWeaponCurrency, upgradePetCurrency) ?: return
    }

    fun setGearPicked(kind: String, id: Int, picked: Boolean) {
        val current = gear.find { it.kind == kind && it.id == id } ?: return
        if (current.locked) return
        gear = gear.map { item ->
            if (item.kind == kind && item.id == id) item.copy(picked = picked) else item
        }
        writeGearPicks()
    }

    fun refreshStatProgress(): Boolean {
        val fresh = readStatProgress()
        if (fresh == statProgress) return false
        statProgress = fresh
        return true
    }

    fun refreshDicePaidCount(): Boolean {
        val config = configRepo.read() ?: return false
        val count = config.optJSONObject("dice")?.optInt("paid_count", diceSettings.paidCount)
            ?: return false
        val safe = count.coerceAtLeast(0)
        if (safe == diceSettings.paidCount) return false
        diceSettings = diceSettings.copy(paidCount = safe)
        return true
    }

    fun setDiceSettings(next: DiceSettings) {
        val safe = next.copy(paidCount = next.paidCount.coerceIn(0, 999))
        diceSettings = safe
        configRepo.writeDice(safe)
    }

    fun refreshPokerPaidCount(): Boolean {
        val config = configRepo.read() ?: return false
        val count = config.optJSONObject("poker")?.optInt("paid_count", pokerSettings.paidCount)
            ?: return false
        val safe = count.coerceAtLeast(0)
        if (safe == pokerSettings.paidCount) return false
        pokerSettings = pokerSettings.copy(paidCount = safe)
        return true
    }

    fun setPokerSettings(next: PokerSettings) {
        val safe = next.copy(paidCount = next.paidCount.coerceIn(0, 999))
        pokerSettings = safe
        configRepo.writePoker(safe)
    }

    fun setStatUpgrades(next: StatUpgradeSettings) {
        statUpgrades = next
        configRepo.writeStatUpgrades(next)
    }

    fun setHospitalCraft(next: HospitalCraftSettings) {
        hospitalCraft = next
        configRepo.writeHospital(next)
        hospitalStamp = File(context.filesDir, BotConfig.FILE_NAME).lastModified()
    }

    fun refreshHospitalCraft(): Boolean {
        val file = File(context.filesDir, BotConfig.FILE_NAME)
        val stamp = if (file.isFile) file.lastModified() else 0L
        if (stamp == hospitalStamp) return false
        hospitalStamp = stamp
        val root = configRepo.read()
        val nextHospital = JsonConfig.parseHospitalCraft(root)
        val nextEvent = JsonConfig.parseEventSettings(root)
        var changed = false
        if (nextHospital != hospitalCraft) {
            hospitalCraft = nextHospital
            changed = true
        }
        if (nextEvent != eventFight) {
            eventFight = nextEvent
            changed = true
        }
        return changed
    }

    fun setEventFight(next: EventFightSettings) {
        eventFight = next
        configRepo.writeEvent(next)
    }

    fun setPvpSettings(next: PvpSettings) {
        val safe = next.copy(maxRefreshes = next.maxRefreshes.coerceIn(0, 20))
        pvpSettings = safe
        configRepo.writePvp(safe)
    }

    fun setMutagens(enabled: Boolean, targets: Map<String, Int>) {
        val kept = linkedMapOf<String, Int>()
        for (letter in mutagenTypes) {
            val level = targets[letter] ?: continue
            if (level in 2..20) kept[letter] = level
        }
        mutagensEnabled = enabled
        mutagenTargets = kept
        configRepo.writeMutagens(enabled, kept)
    }

    fun updateBoss(id: Int, enabled: Boolean, approach: String, invite: String, stop: String) {
        rows = rows.map { row ->
            if (row.id == id) row.copy(enabled = enabled, approach = approach, invite = invite, stop = stop) else row
        }
        writeConfig()
    }

    fun clearBossQueue() {
        if (rows.none { it.enabled }) return
        rows = rows.map { it.copy(enabled = false) }
        writeConfig()
    }

    fun updateSettings(next: GlobalSettings) {
        settings = next.copy(buyQuantity = next.buyQuantity.coerceIn(1, 100))
        writeConfig()
    }

    fun writeStatProgress(root: JSONObject) {
        val file = File(context.filesDir, "stat_progress.json")
        JsonFiles.writeJson(file, root)
        statProgress = readStatProgress()
    }

    private fun ensureBootstrapFiles() {
        configRepo.ensureBootstrap()
        bossDbRepo.ensureBootstrap()
    }

    private fun writeConfig() {
        configRepo.writeBossConfig(rows, settings)
    }

    private fun writeGearPicks() {
        val weapons = gear.filter { it.kind == "weapon" && it.picked && !it.locked }.map { it.id }
        val pets = gear.filter { it.kind == "pet" && it.picked && !it.locked }.map { it.id }
        configRepo.writeGearPicks(weapons, pets)
    }

    private fun applyMutagens(load: ConfigRepository.MutagenLoad) {
        mutagensEnabled = load.enabled
        mutagenTargets = load.targets
    }

    private fun applyGear(load: madhouse.bot.data.repository.GearLoadResult) {
        upgradeWeaponCurrency = load.weaponCurrency
        upgradePetCurrency = load.petCurrency
        gear = load.gear
    }

    private fun applySideActivities(load: ConfigRepository.SideActivityLoad) {
        diceSettings = load.dice
        pokerSettings = load.poker
        statUpgrades = load.statUpgrades
        pvpSettings = load.pvp
    }

    private fun readStatProgress(): StatUpgradeProgress {
        val file = File(context.filesDir, "stat_progress.json")
        val root = LocalJson.read(file) ?: return StatUpgradeProgress()
        fun slot3(key: String): Triple<Int, Int, Int> {
            val node = root.optJSONObject(key) ?: return Triple(0, 0, 0)
            return Triple(
                node.optInt("used", 0),
                node.optInt("limit", 0),
                node.optInt("remaining", 0),
            )
        }
        val (mu, ml, mr) = slot3("madness")
        val (au, al, ar) = slot3("aggression")
        val (ru, rl, rr) = slot3("rage")
        return StatUpgradeProgress(
            madnessUsed = mu,
            madnessLimit = ml,
            madnessRemaining = mr,
            aggressionUsed = au,
            aggressionLimit = al,
            aggressionRemaining = ar,
            rageUsed = ru,
            rageLimit = rl,
            rageRemaining = rr,
        )
    }
}

fun parseUsernames(value: Any?): List<String> {
    val parts = when (value) {
        is String -> value.split(",")
        is JSONArray -> List(value.length()) { index -> value.optString(index) }
        else -> return emptyList()
    }
    val names = mutableListOf<String>()
    val seen = mutableSetOf<String>()
    for (part in parts) {
        val name = part.trim().trimStart('@').trim()
        if (name.isEmpty()) continue
        if (seen.add(name.lowercase())) names.add(name)
    }
    return names
}