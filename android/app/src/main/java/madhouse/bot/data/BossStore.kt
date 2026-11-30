package madhouse.bot.data

import android.content.Context
import android.net.Uri
import madhouse.bot.auth.hasGameAuthSetup
import madhouse.bot.auth.parseTelegramJson
import madhouse.bot.auth.readTelegramFields
import madhouse.bot.auth.readToken
import madhouse.bot.auth.tokenFile
import madhouse.bot.auth.writeTelegramJson
import madhouse.bot.data.repository.BossDatabaseRepository
import madhouse.bot.data.repository.ConfigRepository
import madhouse.bot.data.repository.LocalJson
import madhouse.bot.data.repository.WorksGearRepository
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

class BossStore(private val context: Context) {
    private val configRepo = ConfigRepository(context.filesDir)
    private val bossDbRepo = BossDatabaseRepository(context.filesDir)
    private val worksGearRepo = WorksGearRepository(context.filesDir)
    private val dbFile get() = bossDbRepo.file
    private val worksFile get() = worksGearRepo.worksFile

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
    var statUpgrades: StatUpgradeSettings = StatUpgradeSettings()
        private set
    var statProgress: StatUpgradeProgress = StatUpgradeProgress()
        private set
    var pvpSettings: PvpSettings = PvpSettings()
        private set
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

    fun readSetupSnapshot(): SetupSnapshot {
        val root = context.filesDir
        val token = readToken(tokenFile(root))
        val initFile = File(root, "init_data.txt")
        val db = readObject(dbFile)
        val bosses = db?.optJSONArray("bosses")
        return SetupSnapshot(
            telegram = readTelegramFields(root),
            telegramReady = parseTelegramJson(
                telegramConfigFile(root).takeIf { it.isFile }?.readText().orEmpty(),
            ) != null,
            hasToken = token.isNotBlank() && !token.startsWith("paste "),
            hasInitData = initFile.isFile && initFile.readText(Charsets.UTF_8).trim().contains("hash="),
            hasConfig = configRepo.file.isFile,
            hasDatabase = dbFile.isFile && (bosses?.length() ?: 0) > 0,
            bossCount = bosses?.length() ?: 0,
            canAuthenticate = hasGameAuthSetup(root),
        )
    }

    fun saveTelegramFields(apiId: String, apiHash: String, phone: String, bot: String): String? {
        val id = apiId.trim().toIntOrNull()?.takeIf { it > 0 }
            ?: return "Укажи корректный api_id"
        val hash = apiHash.trim()
        if (hash.length < 8) return "Укажи api_hash"
        writeTelegramJson(context.filesDir, id, hash, phone.trim().ifBlank { null }, bot)
        return null
    }

    fun importTelegramJson(uri: Uri): String? {
        val text = context.contentResolver.openInputStream(uri)?.use {
            it.readBytes().toString(Charsets.UTF_8)
        } ?: return "Файл не открылся"
        return saveTelegramJsonText(text)
    }

    fun saveTelegramJsonText(text: String): String? {
        val cfg = parseTelegramJson(text) ?: return "Нужны api_id и api_hash в JSON"
        writeTelegramJson(context.filesDir, cfg.apiId, cfg.apiHash, cfg.phone, cfg.bot)
        return null
    }

    fun saveGameTokenText(text: String): String? {
        val token = text.trim()
        if (token.isEmpty() || token.startsWith("paste ")) return "Пустой или негодный ключ"
        context.filesDir.resolve("token.txt").writeText(token + "\n", Charsets.UTF_8)
        return null
    }

    fun saveInitDataText(text: String): String? {
        val initData = text.trim()
        if (!initData.contains("hash=")) return "Строка должна содержать подписанный initData (hash=)"
        File(context.filesDir, "init_data.txt").writeText(initData + "\n", Charsets.UTF_8)
        return null
    }

    fun importJsonText(target: File, requiredKey: String?, text: String): String? {
        val parsed = try {
            JSONObject(text.trim())
        } catch (_: Exception) {
            return "Это не JSON"
        }
        if (requiredKey != null && parsed.optJSONArray(requiredKey) == null) {
            return "В файле нет списка $requiredKey"
        }
        JsonFiles.writeAtomic(target, text.trim())
        reload()
        return null
    }

    private fun ensureBootstrapFiles() {
        configRepo.ensureBootstrap()
        bossDbRepo.ensureBootstrap()
    }

    private fun telegramConfigFile(root: File): File = File(root, "telegram.json")

    fun importConfigText(text: String): String? = importJsonText(configRepo.file, "bosses", text)

    fun importDatabaseText(text: String): String? = importJsonText(dbFile, "bosses", text)

    fun importConfig(uri: Uri): String? = import(uri, configRepo.file, "bosses")

    fun importDatabase(uri: Uri): String? = import(uri, dbFile, "bosses")

    fun importWorks(uri: Uri): String? = import(uri, worksFile, "works")

    fun importToken(uri: Uri): String? {
        val text = context.contentResolver.openInputStream(uri)?.use {
            it.readBytes().toString(Charsets.UTF_8).trim()
        } ?: return "Файл не открылся"
        if (text.isEmpty() || text.startsWith("paste ")) {
            return "Пустой или негодный ключ"
        }
        context.filesDir.resolve("token.txt").writeText(text + "\n", Charsets.UTF_8)
        return null
    }

    /** Kill count and remaining loot change in boss_drops.json while the loop runs. */
    fun refreshProgress(): Boolean {
        val (next, changed) = bossDbRepo.refreshProgress(rows)
        if (changed) rows = next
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

    /** Счётчик paid_count мог изменить движок — подтянуть в UI. */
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

    fun setStatUpgrades(next: StatUpgradeSettings) {
        statUpgrades = next
        configRepo.writeStatUpgrades(next)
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

    fun updateSettings(next: GlobalSettings) {
        settings = next.copy(buyQuantity = next.buyQuantity.coerceIn(1, 100))
        writeConfig()
    }

    private fun import(uri: Uri, target: File, requiredKey: String): String? {
        val text = context.contentResolver.openInputStream(uri)?.use { it.readBytes().toString(Charsets.UTF_8) }
            ?: return "Файл не открылся"
        val parsed = try {
            JSONObject(text)
        } catch (_: Exception) {
            return "Это не JSON"
        }
        if (parsed.optJSONArray(requiredKey) == null) {
            return "В файле нет списка $requiredKey"
        }
        JsonFiles.writeAtomic(target, text.trim())
        reload()
        return null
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
        statUpgrades = load.statUpgrades
        pvpSettings = load.pvp
    }

    private fun readStatProgress(): StatUpgradeProgress {
        val file = File(context.filesDir, "stat_progress.json")
        val root = readObject(file) ?: return StatUpgradeProgress()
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

    fun writeStatProgress(root: JSONObject) {
        val file = File(context.filesDir, "stat_progress.json")
        JsonFiles.writeJson(file, root)
        statProgress = readStatProgress()
    }

    private fun readObject(file: File): JSONObject? = LocalJson.read(file)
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