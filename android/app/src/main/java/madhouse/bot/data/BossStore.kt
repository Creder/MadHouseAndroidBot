package madhouse.bot.data

import android.content.Context
import android.net.Uri
import madhouse.bot.auth.hasGameAuthSetup
import madhouse.bot.auth.parseTelegramJson
import madhouse.bot.auth.readTelegramFields
import madhouse.bot.auth.readToken
import madhouse.bot.auth.tokenFile
import madhouse.bot.auth.writeTelegramJson
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

class BossStore(private val context: Context) {
    private val configFile = File(context.filesDir, "boss_clicker.json")
    private val dbFile = File(context.filesDir, "boss_drops.json")
    private val worksFile = File(context.filesDir, "works.json")
    private val gearFile = File(context.filesDir, "gear.json")
    private val stashFile = File(context.filesDir, "stash.json")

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
        loadStash()
        stashLinks = readStashLinks()
        val config = readObject(configFile)
        val db = readObject(dbFile)
        if (config == null && db == null) {
            rows = emptyList()
            settings = GlobalSettings()
            loadWorks(null)
            loadMutagens(null)
            loadGear(null)
            upgradeWeaponCurrency = "gold"
            upgradePetCurrency = "gold"
            message = "База пуста — импортируй boss_drops.json в Настройках или отсканируй боссов после импорта."
            return
        }
        settings = config?.let(::readSettings) ?: GlobalSettings()
        rows = merge(db, config)
        loadWorks(config)
        loadMutagens(config)
        loadGear(config)
        loadSideActivities(config)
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
            hasConfig = configFile.isFile,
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
        target.parentFile?.mkdirs()
        target.writeText(text.trim() + "\n", Charsets.UTF_8)
        reload()
        return null
    }

    private fun ensureBootstrapFiles() {
        if (!configFile.isFile) {
            writeRoot(
                JSONObject()
                    .put("bosses", JSONArray())
                    .put("work_ids", JSONArray())
                    .put("upgrade_weapons", JSONArray())
                    .put("upgrade_pets", JSONArray()),
            )
        }
        if (!dbFile.isFile) {
            dbFile.writeText("""{"bosses":[]}""" + "\n", Charsets.UTF_8)
        }
    }

    private fun telegramConfigFile(root: File): File = File(root, "telegram.json")

    fun importConfigText(text: String): String? = importJsonText(configFile, "bosses", text)

    fun importDatabaseText(text: String): String? = importJsonText(dbFile, "bosses", text)

    fun importConfig(uri: Uri): String? = import(uri, configFile, "bosses")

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
        val bosses = readObject(dbFile)?.optJSONArray("bosses") ?: return false
        val byId = HashMap<Int, JSONObject>(bosses.length())
        for (index in 0 until bosses.length()) {
            val item = bosses.optJSONObject(index) ?: continue
            val id = item.optInt("id", -1)
            if (id > 0) byId[id] = item
        }
        var changed = false
        rows = rows.map { row ->
            val item = byId[row.id] ?: return@map row
            val next = applyProgress(row, item)
            if (next == row) {
                row
            } else {
                changed = true
                next
            }
        }
        return changed
    }

    fun refreshWorks(): Boolean {
        val items = readObject(worksFile)?.optJSONArray("works") ?: return false
        val cycles = HashMap<Int, Int>(items.length())
        val stashIds = HashMap<Int, Int>()
        for (index in 0 until items.length()) {
            val item = items.optJSONObject(index) ?: continue
            val id = item.optInt("id", -1)
            if (id <= 0) continue
            cycles[id] = item.optInt("cycles", 0)
            val setId = item.intOrNull("stashSetId")
            if (setId != null && setId > 0) stashIds[id] = setId
        }
        var changed = false
        works = works.map { row ->
            val count = cycles[row.id] ?: return@map row
            val setId = stashIds[row.id] ?: row.stashSetId
            if (count == row.cycles && setId == row.stashSetId) row else {
                changed = true
                row.copy(cycles = count, stashSetId = setId)
            }
        }
        return changed
    }

    fun refreshStashLinks(): Boolean {
        val fresh = readStashLinks()
        if (fresh == stashLinks) return false
        stashLinks = fresh
        return true
    }

    fun setWorkEnabled(id: Int, enabled: Boolean) {
        works = works.map { row -> if (row.id == id) row.copy(enabled = enabled) else row }
        val root = readObject(configFile) ?: JSONObject()
        val ids = JSONArray()
        works.filter { it.enabled }.forEach { ids.put(it.id) }
        root.put("work_ids", ids)
        writeRoot(root)
    }

    fun setBefriend(value: Boolean) {
        settings = settings.copy(befriend = value)
        val root = readObject(configFile) ?: JSONObject()
        root.put("befriend", yesNo(value))
        writeRoot(root)
    }

    fun refreshGear(): Boolean {
        val file = readObject(gearFile) ?: return false
        val fresh = readGearRows(file, pickedIds(readObject(configFile)))
        if (fresh == gear) return false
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
        val root = readObject(configFile) ?: JSONObject()
        val key = if (kind == "weapon") "upgrade_weapon_currency" else "upgrade_pet_currency"
        root.put(key, next)
        writeRoot(root)
        val file = readObject(gearFile) ?: return
        gear = readGearRows(file, pickedIds(root))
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
        val config = readObject(configFile) ?: return false
        val count = config.optJSONObject("dice")?.optInt("paid_count", diceSettings.paidCount)
            ?: return false
        val safe = count.coerceAtLeast(0)
        if (safe == diceSettings.paidCount) return false
        diceSettings = diceSettings.copy(paidCount = safe)
        return true
    }

    fun setDiceSettings(next: DiceSettings) {
        diceSettings = next.copy(paidCount = next.paidCount.coerceIn(0, 999))
        val root = readObject(configFile) ?: JSONObject()
        root.put(
            "dice",
            JSONObject()
                .put("enabled", yesNo(next.enabled))
                .put("free", yesNo(next.freePlay))
                .put("paid", yesNo(next.paidPlay))
                .put("paid_count", next.paidCount)
                .put("priority_combos", next.priorityCombos.joinToString(",")),
        )
        writeRoot(root)
    }

    fun setStatUpgrades(next: StatUpgradeSettings) {
        statUpgrades = next
        val root = readObject(configFile) ?: JSONObject()
        root.put(
            "character_stats",
            JSONObject()
                .put("madness", yesNo(next.madness))
                .put("aggression", yesNo(next.aggression))
                .put("rage", yesNo(next.rage)),
        )
        writeRoot(root)
    }

    fun setPvpSettings(next: PvpSettings) {
        pvpSettings = next.copy(maxRefreshes = next.maxRefreshes.coerceIn(0, 20))
        val root = readObject(configFile) ?: JSONObject()
        root.put(
            "pvp",
            JSONObject()
                .put("enabled", yesNo(next.enabled))
                .put("buy_energy_pills", yesNo(next.buyEnergyPills))
                .put("buy_medkits", yesNo(next.buyMedkits))
                .put("max_refreshes", next.maxRefreshes),
        )
        writeRoot(root)
    }

    fun setMutagens(enabled: Boolean, targets: Map<String, Int>) {
        val kept = linkedMapOf<String, Int>()
        for (letter in mutagenTypes) {
            val level = targets[letter] ?: continue
            if (level in 2..20) kept[letter] = level
        }
        mutagensEnabled = enabled
        mutagenTargets = kept
        val root = readObject(configFile) ?: JSONObject()
        val payload = JSONObject().put("enabled", yesNo(enabled))
        val encoded = JSONObject()
        kept.forEach { (letter, level) -> encoded.put(letter, level) }
        payload.put("targets", encoded)
        root.put("mutagens", payload)
        writeRoot(root)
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
        target.writeText(text, Charsets.UTF_8)
        reload()
        return null
    }

    private fun merge(db: JSONObject?, config: JSONObject?): List<BossRow> {
        val configured = readConfigured(config)
        val byName = linkedMapOf<String, BossRow>()
        val rows = mutableListOf<BossRow>()
        val bosses = db?.optJSONArray("bosses")
        if (bosses != null) {
            for (index in 0 until bosses.length()) {
                val item = bosses.optJSONObject(index) ?: continue
                val id = item.optInt("id", -1)
                if (id <= 0) continue
                val name = item.optString("name").ifBlank { id.toString() }
                val place = locatedBoss(
                    id,
                    item.optString("floor"),
                    if (item.has("floorNumber") && !item.isNull("floorNumber")) {
                        item.optInt("floorNumber", 10_000)
                    } else {
                        10_000
                    },
                    item.optString("blockCode"),
                )
                val row = applyProgress(
                    BossRow(
                        id = id,
                        name = name,
                        enabled = false,
                        stop = "never",
                        approach = "invites",
                        invite = "none",
                        floor = place.floor,
                        floorNumber = place.floorNumber,
                        blockCode = place.blockCode,
                        blockName = item.optString("blockName"),
                        killCount = 0,
                        remaining = emptyList(),
                        unlocked = emptyList(),
                    ),
                    item,
                )
                rows.add(row)
                byName.putIfAbsent(normalize(name), row)
                val english = item.optString("nameEn")
                if (english.isNotBlank()) byName.putIfAbsent(normalize(english), row)
            }
        }
        val enabledIds = mutableListOf<Int>()
        for ((name, stop, approach, invite) in configured) {
            val row = byName[normalize(name)]
            if (row == null) {
                if (rows.none { normalize(it.name) == normalize(name) }) {
                    rows.add(
                        BossRow(
                            id = -rows.size - 1,
                            name = name,
                            enabled = true,
                            stop = stop,
                            approach = approach,
                            invite = invite,
                            floor = "",
                            floorNumber = 10_000,
                            blockCode = "",
                            blockName = "",
                            killCount = 0,
                            remaining = emptyList(),
                            unlocked = emptyList(),
                        ),
                    )
                }
                continue
            }
            if (row.id in enabledIds) continue
            val updated = row.copy(enabled = true, stop = stop, approach = approach, invite = invite)
            val at = rows.indexOfFirst { it.id == row.id }
            if (at >= 0) rows[at] = updated
            byName[normalize(name)] = updated
            enabledIds.add(row.id)
        }
        val enabled = enabledIds.mapNotNull { id -> rows.find { it.id == id } }
        val rest = rows.filter { it.id !in enabledIds }.sortedBy { it.id }
        return enabled + rest
    }

    private fun writeConfig() {
        val root = readObject(configFile) ?: JSONObject()
        val bosses = JSONArray()
        for (row in rows) {
            if (!row.enabled || row.name.isBlank()) continue
            bosses.put(
                JSONObject()
                    .put("name", row.name)
                    .put("stop", row.stop)
                    .put("approach", row.approach)
                    .put("invite", row.invite),
            )
        }
        root.put("bosses", bosses)
        root.put("accept_from", settings.acceptFrom.joinToString(", "))
        root.put("accept_from_invite", yesNo(settings.acceptFromInvite))
        root.put("invite_wait_seconds", jsonNumber(settings.inviteWaitSeconds))
        root.put(
            "medkits",
            JSONObject()
                .put("use", yesNo(settings.useMedkits))
                .put("buy", yesNo(settings.buyMedkits))
                .put("buy_quantity", settings.buyQuantity)
                .put("prevent_death", yesNo(settings.preventDeath))
                .put("type", settings.medkitType),
        )
        root.put("befriend", yesNo(settings.befriend))
        writeRoot(root)
    }

    private fun readSettings(config: JSONObject): GlobalSettings {
        val medkits = config.optJSONObject("medkits")
        val wait = config.optDouble("invite_wait_seconds", 10.0)
        return GlobalSettings(
            inviteWaitSeconds = if (wait.isFinite() && wait >= 0) wait else 10.0,
            acceptFrom = parseUsernames(config.opt("accept_from")),
            acceptFromInvite = yes(config.opt("accept_from_invite")),
            useMedkits = medkits?.let { yes(it.opt("use"), default = true) } ?: true,
            preventDeath = medkits?.let { yes(it.opt("prevent_death"), default = true) } ?: true,
            buyMedkits = medkits?.let { yes(it.opt("buy"), default = true) } ?: true,
            buyQuantity = (medkits?.optInt("buy_quantity", 100) ?: 100).coerceIn(1, 100),
            medkitType = when (medkits?.optString("type")) {
                "heal_full" -> "heal_full"
                else -> "heal_10"
            },
            befriend = yes(config.opt("befriend"), default = true),
        )
    }

    private fun loadWorks(config: JSONObject?) {
        val picked = mutableSetOf<Int>()
        val ids = config?.optJSONArray("work_ids")
        if (ids != null) {
            for (index in 0 until ids.length()) {
                val id = ids.optInt(index)
                if (id > 0) picked.add(id)
            }
        }
        val items = readObject(worksFile)?.optJSONArray("works")
        if (items == null) {
            works = emptyList()
            return
        }
        val rows = mutableListOf<WorkRow>()
        for (index in 0 until items.length()) {
            val item = items.optJSONObject(index) ?: continue
            val id = item.optInt("id", -1)
            if (id <= 0) continue
            val floorNumber = if (item.has("floorNumber") && !item.isNull("floorNumber")) {
                item.optInt("floorNumber", 10_000)
            } else {
                10_000
            }
            val stashSetId = item.intOrNull("stashSetId")?.takeIf { it > 0 }
            rows.add(
                WorkRow(
                    id = id,
                    title = item.optString("title").ifBlank { id.toString() },
                    cycles = item.optInt("cycles", 0).coerceAtLeast(0),
                    floor = item.optString("floor"),
                    floorNumber = floorNumber,
                    blockCode = item.optString("blockCode"),
                    blockName = item.optString("blockName"),
                    enabled = id in picked,
                    stashSetId = stashSetId,
                ),
            )
        }
        works = rows
    }

    private fun loadMutagens(config: JSONObject?) {
        val raw = config?.optJSONObject("mutagens")
        mutagensEnabled = raw?.let { yes(it.opt("enabled")) } ?: false
        val targets = linkedMapOf<String, Int>()
        val encoded = raw?.optJSONObject("targets")
        if (encoded != null) {
            for (letter in mutagenTypes) {
                if (!encoded.has(letter) || encoded.isNull(letter)) continue
                val level = when (val value = encoded.opt(letter)) {
                    is Int -> value
                    is Long -> value.toInt()
                    is Double -> value.toInt()
                    is String -> value.toIntOrNull()
                    else -> null
                }
                if (level != null && level in 2..20) targets[letter] = level
            }
        }
        mutagenTargets = targets
    }

    private fun loadGear(config: JSONObject?) {
        upgradeWeaponCurrency = normalizeUpgradeCurrency(config?.optString("upgrade_weapon_currency"))
        upgradePetCurrency = normalizeUpgradeCurrency(config?.optString("upgrade_pet_currency"))
        val file = readObject(gearFile)
        val picks = pickedIds(config)
        gear = if (file == null) emptyList() else readGearRows(file, picks)
        if (file == null || config == null) return
        val keptWeapons = gear.filter { it.kind == "weapon" && it.picked }.map { it.id }.toSet()
        val keptPets = gear.filter { it.kind == "pet" && it.picked }.map { it.id }.toSet()
        if (keptWeapons != picks.first || keptPets != picks.second) writeGearPicks()
    }

    private fun pickedIds(config: JSONObject?): Pair<Set<Int>, Set<Int>> {
        fun ids(key: String): Set<Int> {
            val array = config?.optJSONArray(key) ?: return emptySet()
            return buildSet {
                for (index in 0 until array.length()) {
                    val id = array.optInt(index)
                    if (id > 0) add(id)
                }
            }
        }
        return ids("upgrade_weapons") to ids("upgrade_pets")
    }

    private fun readGearRows(file: JSONObject, picks: Pair<Set<Int>, Set<Int>>): List<GearItem> {
        fun rows(key: String, kind: String, picked: Set<Int>, currency: String): List<GearItem> {
            val array = file.optJSONArray(key) ?: return emptyList()
            val items = mutableListOf<GearItem>()
            for (index in 0 until array.length()) {
                val row = array.optJSONObject(index) ?: continue
                val id = row.optInt("id", -1)
                if (id <= 0) continue
                val level = row.optInt("level", 0).coerceAtLeast(0)
                val cap = row.optInt("max_level", 50).coerceAtLeast(1)
                val item = GearItem(
                    kind = kind,
                    id = id,
                    name = row.optString("name").ifBlank { "#$id" },
                    level = level,
                    maxLevel = cap,
                    cost = upgradeCost(row, currency),
                    equipped = row.optBoolean("equipped"),
                    picked = id in picked,
                )
                items.add(item.copy(picked = item.picked && !item.locked))
            }
            return items
        }
        return rows("weapons", "weapon", picks.first, upgradeWeaponCurrency) +
            rows("pets", "pet", picks.second, upgradePetCurrency)
    }

    private fun writeGearPicks() {
        val root = readObject(configFile) ?: JSONObject()
        val weapons = JSONArray()
        val pets = JSONArray()
        for (item in gear) {
            if (!item.picked || item.locked) continue
            if (item.kind == "weapon") weapons.put(item.id) else pets.put(item.id)
        }
        root.put("upgrade_weapons", weapons)
        root.put("upgrade_pets", pets)
        writeRoot(root)
    }

    private fun writeRoot(root: JSONObject) {
        configFile.writeText(unescapeUnicode(root.toString(2)) + "\n", Charsets.UTF_8)
    }

    private fun readConfigured(config: JSONObject?): List<ConfigBoss> {
        val bosses = config?.optJSONArray("bosses") ?: return emptyList()
        val parsed = mutableListOf<ConfigBoss>()
        val seen = mutableSetOf<String>()
        for (index in 0 until bosses.length()) {
            val item = bosses.optJSONObject(index) ?: continue
            val name = item.optString("name").trim()
            if (name.isEmpty()) continue
            val key = normalize(name)
            if (!seen.add(key)) continue
            parsed.add(
                ConfigBoss(
                    name = name,
                    stop = item.optString("stop", "either").takeIf { it in stopCodes } ?: "either",
                    approach = item.optString("approach", "invites").takeIf { it in approachCodes } ?: "invites",
                    invite = normalizeInvite(item.opt("invite")),
                ),
            )
        }
        return parsed
    }

    private fun applyProgress(row: BossRow, item: JSONObject): BossRow = row.copy(
        killCount = item.optInt("killCount", row.killCount).coerceAtLeast(0),
        remaining = readDrops(item.optJSONArray("remaining")),
        unlocked = readDrops(item.optJSONArray("unlocked")),
        rewardExp = item.intOrNull("rewardExp"),
        rewardGold = item.intOrNull("rewardGold"),
        rewardPills = item.intOrNull("rewardPills"),
        rewardUntilLevel = item.intOrNull("rewardUntilLevel"),
        playerLevel = item.intOrNull("playerLevel"),
        rewardEligible = item.boolOrNull("isRewardEligible"),
        mutagens = readNames(item.optJSONArray("mutagens")),
        catalyst = item.optBoolean("catalyst", false),
    )

    private fun JSONObject.intOrNull(key: String): Int? {
        if (!has(key) || isNull(key)) return null
        return when (val value = opt(key)) {
            is Int -> value
            is Long -> value.toInt()
            is Double -> value.toInt()
            is String -> value.toIntOrNull()
            else -> null
        }
    }

    private fun JSONObject.boolOrNull(key: String): Boolean? {
        if (!has(key) || isNull(key)) return null
        return when (val value = opt(key)) {
            is Boolean -> value
            is String -> when (value.lowercase()) {
                "true" -> true
                "false" -> false
                else -> null
            }
            else -> null
        }
    }

    private fun readNames(array: JSONArray?): List<String> {
        if (array == null) return emptyList()
        return buildList {
            for (index in 0 until array.length()) {
                val name = array.optString(index).trim()
                if (name.isNotEmpty()) add(name)
            }
        }
    }

    private fun readDrops(array: JSONArray?): List<DropItem> {
        if (array == null) return emptyList()
        val items = mutableListOf<DropItem>()
        for (index in 0 until array.length()) {
            val item = array.optJSONObject(index) ?: continue
            val type = item.optString("type")
            if (!isTrackedDrop(type)) continue
            val name = item.optString("name").ifBlank { "#${item.optInt("entityId")}" }
            items.add(
                DropItem(
                    type = type,
                    name = name,
                    entityId = item.takeIf { it.has("entityId") }?.optInt("entityId"),
                    zoneId = item.takeIf { it.has("zoneId") }?.optInt("zoneId"),
                ),
            )
        }
        return items
    }

    private fun loadStash() {
        val items = readObject(stashFile)?.optJSONArray("sets")
        if (items == null) {
            stashSets = emptyList()
            return
        }
        val sets = mutableListOf<StashSet>()
        for (index in 0 until items.length()) {
            val item = items.optJSONObject(index) ?: continue
            val id = item.optInt("id", -1)
            if (id <= 0) continue
            val rawPieces = item.optJSONArray("pieces") ?: JSONArray()
            val pieces = mutableListOf<StashPiece>()
            for (pieceIndex in 0 until rawPieces.length()) {
                val piece = rawPieces.optJSONObject(pieceIndex) ?: continue
                pieces.add(
                    StashPiece(
                        id = piece.optInt("id", pieceIndex + 1),
                        owned = piece.optInt("owned", 0).coerceAtLeast(0),
                        title = piece.optString("title"),
                        purchaseUnlocked = piece.optBoolean("purchaseUnlocked", true),
                    ),
                )
            }
            sets.add(
                StashSet(
                    id = id,
                    title = item.optString("title").ifBlank { "Набор $id" },
                    description = item.optString("description"),
                    kind = item.optString("kind"),
                    crafted = item.optInt("crafted", 0).coerceAtLeast(0),
                    sortOrder = item.optInt("sortOrder", id),
                    pieces = pieces,
                ),
            )
        }
        stashSets = sets
    }

    private fun loadSideActivities(config: JSONObject?) {
        val dice = config?.optJSONObject("dice")
        val combos = dice?.optString("priority_combos").orEmpty()
            .split(",")
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .toSet()
        diceSettings = DiceSettings(
            enabled = yes(dice?.opt("enabled")),
            freePlay = yes(dice?.opt("free"), default = true),
            paidPlay = yes(dice?.opt("paid")),
            paidCount = dice?.optInt("paid_count", 0)?.coerceAtLeast(0) ?: 0,
            priorityCombos = combos.ifEmpty { defaultDiceCombos.toSet() },
        )
        val stats = config?.optJSONObject("character_stats")
        statUpgrades = StatUpgradeSettings(
            madness = yes(stats?.opt("madness"), default = true),
            aggression = yes(stats?.opt("aggression"), default = true),
            rage = yes(stats?.opt("rage")),
        )
        val pvp = config?.optJSONObject("pvp")
        pvpSettings = PvpSettings(
            enabled = yes(pvp?.opt("enabled")),
            buyEnergyPills = yes(pvp?.opt("buy_energy_pills"), default = true),
            buyMedkits = yes(pvp?.opt("buy_medkits"), default = true),
            maxRefreshes = pvp?.optInt("max_refreshes", 5)?.coerceAtLeast(0) ?: 5,
        )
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
        file.parentFile?.mkdirs()
        file.writeText(root.toString(2) + "\n")
        statProgress = readStatProgress()
    }

    private fun readStashLinks(): List<BossStashLink> {
        val bosses = readObject(dbFile)?.optJSONArray("bosses") ?: return emptyList()
        val links = mutableListOf<BossStashLink>()
        for (index in 0 until bosses.length()) {
            val boss = bosses.optJSONObject(index) ?: continue
            val name = boss.optString("name").ifBlank { boss.optInt("id").toString() }
            val stash = boss.optJSONArray("stash") ?: continue
            for (pieceIndex in 0 until stash.length()) {
                val piece = stash.optJSONObject(pieceIndex) ?: continue
                val setId = piece.intOrNull("setId") ?: continue
                if (setId <= 0) continue
                links.add(
                    BossStashLink(
                        bossName = name,
                        setId = setId,
                        ingredientId = piece.intOrNull("ingredientId") ?: 0,
                    ),
                )
            }
        }
        return links
    }

    private fun readObject(file: File): JSONObject? {
        if (!file.isFile) return null
        return try {
            JSONObject(file.readText(Charsets.UTF_8))
        } catch (_: Exception) {
            null
        }
    }
}

private data class ConfigBoss(
    val name: String,
    val stop: String,
    val approach: String,
    val invite: String,
)

private val stopCodes = stopLabels.map { it.first }.toSet()
private val approachCodes = approachLabels.map { it.first }.toSet()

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

private fun normalize(value: String): String = value.trim().lowercase().split(Regex("\\s+")).joinToString(" ")

private fun normalizeInvite(value: Any?): String = when (value) {
    is Boolean -> if (value) "all" else "none"
    is String -> when (value.trim().lowercase()) {
        "yes", "all" -> "all"
        "clan" -> "clan"
        "no", "none", "" -> "none"
        else -> "none"
    }
    else -> "none"
}

private fun yes(value: Any?, default: Boolean = false): Boolean = when (value) {
    is Boolean -> value
    is String -> value.trim().equals("yes", ignoreCase = true)
    else -> default
}

private fun yesNo(value: Boolean): String = if (value) "yes" else "no"

private fun jsonNumber(value: Double): Number =
    if (value % 1.0 == 0.0) value.toInt() else value

private fun unescapeUnicode(text: String): String =
    Regex("""\\u([0-9a-fA-F]{4})""").replace(text) { match ->
        match.groupValues[1].toInt(16).toChar().toString()
    }
