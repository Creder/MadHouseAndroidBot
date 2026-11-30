package madhouse.bot

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.withContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import madhouse.bot.data.BattleSnapshot
import madhouse.bot.data.BossRow
import madhouse.bot.engine.BotEngine
import madhouse.bot.engine.EngineBridge
import madhouse.bot.engine.game.GameApi
import madhouse.bot.engine.game.PlayerBoard
import madhouse.bot.engine.game.PlayerCard
import madhouse.bot.engine.game.readPlayer
import madhouse.bot.engine.game.refreshStash
import madhouse.bot.engine.game.scanBosses
import madhouse.bot.engine.game.scanGear
import madhouse.bot.engine.game.parseStatProgressFromMe
import madhouse.bot.engine.game.scanWorks
import madhouse.bot.engine.parseBattlePanel
import madhouse.bot.data.BossStashLink
import madhouse.bot.data.BossStore
import madhouse.bot.data.FloorGroup
import madhouse.bot.data.GearItem
import madhouse.bot.data.GlobalSettings
import madhouse.bot.data.DiceSettings
import madhouse.bot.data.PvpSettings
import madhouse.bot.data.StatUpgradeProgress
import madhouse.bot.data.StatUpgradeSettings
import madhouse.bot.auth.hasGameAuthSetup
import madhouse.bot.data.SetupSnapshot
import madhouse.bot.data.StashSet
import madhouse.bot.data.TelegramFields
import madhouse.bot.data.WorkFloor
import madhouse.bot.data.groupBosses
import madhouse.bot.data.groupWorks
import madhouse.bot.service.BotService

class BossViewModel(application: Application) : AndroidViewModel(application) {
    private val store = BossStore(application.applicationContext)

    private val floorsFlow = kotlinx.coroutines.flow.MutableStateFlow<List<FloorGroup>>(emptyList())
    private val worksFlow = kotlinx.coroutines.flow.MutableStateFlow<List<WorkFloor>>(emptyList())
    private val stashFlow = kotlinx.coroutines.flow.MutableStateFlow<List<StashSet>>(emptyList())
    private val stashLinksFlow = kotlinx.coroutines.flow.MutableStateFlow<List<BossStashLink>>(emptyList())
    private val mutagenOnFlow = kotlinx.coroutines.flow.MutableStateFlow(false)
    private val mutagenTargetsFlow = kotlinx.coroutines.flow.MutableStateFlow<Map<String, Int>>(emptyMap())
    private val gearFlow = kotlinx.coroutines.flow.MutableStateFlow<List<GearItem>>(emptyList())
    private val upgradeWeaponCurrencyFlow = kotlinx.coroutines.flow.MutableStateFlow("gold")
    private val upgradePetCurrencyFlow = kotlinx.coroutines.flow.MutableStateFlow("gold")
    private val scanningWorksFlow = kotlinx.coroutines.flow.MutableStateFlow(false)
    private val scanningStashFlow = kotlinx.coroutines.flow.MutableStateFlow(false)
    private val scanningBossesFlow = kotlinx.coroutines.flow.MutableStateFlow(false)
    private val scanningGearFlow = kotlinx.coroutines.flow.MutableStateFlow(false)
    private val diceFlow = kotlinx.coroutines.flow.MutableStateFlow(DiceSettings())
    private val statUpgradesFlow = kotlinx.coroutines.flow.MutableStateFlow(StatUpgradeSettings())
    private val statProgressFlow = kotlinx.coroutines.flow.MutableStateFlow(StatUpgradeProgress())
    private val pvpFlow = kotlinx.coroutines.flow.MutableStateFlow(PvpSettings())
    private val settingsFlow = kotlinx.coroutines.flow.MutableStateFlow(GlobalSettings())
    private val messageFlow = kotlinx.coroutines.flow.MutableStateFlow<String?>(null)
    private val toastFlow = kotlinx.coroutines.flow.MutableStateFlow<String?>(null)
    private val setupFlow = kotlinx.coroutines.flow.MutableStateFlow(SetupSnapshot())

    val floors: StateFlow<List<FloorGroup>> = floorsFlow
    val works: StateFlow<List<WorkFloor>> = worksFlow
    val stashSets: StateFlow<List<StashSet>> = stashFlow
    val stashLinks: StateFlow<List<BossStashLink>> = stashLinksFlow
    val mutagensEnabled: StateFlow<Boolean> = mutagenOnFlow
    val mutagenTargets: StateFlow<Map<String, Int>> = mutagenTargetsFlow
    val gear: StateFlow<List<GearItem>> = gearFlow
    val upgradeWeaponCurrency: StateFlow<String> = upgradeWeaponCurrencyFlow
    val upgradePetCurrency: StateFlow<String> = upgradePetCurrencyFlow
    val scanningWorks: StateFlow<Boolean> = scanningWorksFlow
    val scanningStash: StateFlow<Boolean> = scanningStashFlow
    val scanningBosses: StateFlow<Boolean> = scanningBossesFlow
    val scanningGear: StateFlow<Boolean> = scanningGearFlow
    val settings: StateFlow<GlobalSettings> = settingsFlow
    val message: StateFlow<String?> = messageFlow
    val battle: StateFlow<BattleSnapshot> = EngineBridge.battle
        .map { parseBattlePanel(it.second) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), BattleSnapshot())
    val mainLog: StateFlow<List<String>> = EngineBridge.logs
        .map { rows -> rows.filter { it.first == "Main" }.map { it.second }.takeLast(80) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val activityLog: StateFlow<List<String>> = EngineBridge.logs
        .map { rows ->
            rows
                .filter { it.first == "Main" || it.first == "Battle" || it.first == "Friend" }
                .map { (channel, text) ->
                    val prefix = when (channel) {
                        "Battle" -> "Бой"
                        "Friend" -> "Друзья"
                        else -> "Основной"
                    }
                    "$prefix: $text"
                }
                .takeLast(30)
        }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val workLog: StateFlow<List<String>> = EngineBridge.logs
        .map { rows -> rows.filter { it.first == "Work" }.map { it.second }.takeLast(40) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val mutagenLog: StateFlow<List<String>> = EngineBridge.logs
        .map { rows -> rows.filter { it.first == "Mutagen" }.map { it.second }.takeLast(40) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val gearLog: StateFlow<List<String>> = EngineBridge.logs
        .map { rows -> rows.filter { it.first == "Gear" }.map { it.second }.takeLast(40) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val diceLog: StateFlow<List<String>> = EngineBridge.logs
        .map { rows -> rows.filter { it.first == "Dice" }.map { it.second }.takeLast(40) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val pvpLog: StateFlow<List<String>> = EngineBridge.logs
        .map { rows -> rows.filter { it.first == "Pvp" }.map { it.second }.takeLast(40) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val sessionDrops: StateFlow<List<String>> = EngineBridge.sessionDrops
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val diceSettings: StateFlow<DiceSettings> = diceFlow
    val statUpgrades: StateFlow<StatUpgradeSettings> = statUpgradesFlow
    val statProgress: StateFlow<StatUpgradeProgress> = statProgressFlow
    val pvpSettings: StateFlow<PvpSettings> = pvpFlow
    val setup: StateFlow<SetupSnapshot> = setupFlow
    val player: StateFlow<PlayerCard> = PlayerBoard.card
    val engineRunning: StateFlow<Boolean> = EngineBridge.engineRunning
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)
    val toast: StateFlow<String?> = toastFlow

    val queueCount: Int
        get() = store.rows.count { it.enabled }

    val queueUniqueRemaining: Int
        get() = store.rows.filter { it.enabled }.sumOf { it.remaining.size }

    val running: StateFlow<Boolean> = BotService.running.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5_000),
        false,
    )

    init {
        reload()
        viewModelScope.launch(Dispatchers.IO) {
            while (isActive) {
                refreshPlayer()
                delay(20_000)
            }
        }
        viewModelScope.launch {
            var wasRunning = false
            while (isActive) {
                val running = EngineBridge.engineRunning.value
                if (running || wasRunning) {
                    if (store.refreshProgress()) {
                        floorsFlow.value = groupBosses(store.rows)
                    }
                    if (store.refreshWorks()) {
                        worksFlow.value = groupWorks(store.works)
                    }
                    if (store.refreshStashLinks()) {
                        stashLinksFlow.value = store.stashLinks
                    }
                    if (store.refreshGear()) {
                        gearFlow.value = store.gear
                    }
                    if (store.refreshStatProgress()) {
                        statProgressFlow.value = store.statProgress
                    }
                    if (store.refreshDicePaidCount()) {
                        diceFlow.value = store.diceSettings
                    }
                }
                wasRunning = running
                delay(2_000)
            }
        }
    }

    fun reload() {
        store.reload()
        floorsFlow.value = groupBosses(store.rows)
        worksFlow.value = groupWorks(store.works)
        stashFlow.value = store.stashSets
        stashLinksFlow.value = store.stashLinks
        mutagenOnFlow.value = store.mutagensEnabled
        mutagenTargetsFlow.value = store.mutagenTargets
        gearFlow.value = store.gear
        upgradeWeaponCurrencyFlow.value = store.upgradeWeaponCurrency
        upgradePetCurrencyFlow.value = store.upgradePetCurrency
        diceFlow.value = store.diceSettings
        statUpgradesFlow.value = store.statUpgrades
        statProgressFlow.value = store.statProgress
        pvpFlow.value = store.pvpSettings
        settingsFlow.value = store.settings
        messageFlow.value = store.message
        setupFlow.value = store.readSetupSnapshot()
    }

    private fun refreshSetup() {
        setupFlow.value = store.readSetupSnapshot()
    }

    fun clearToast() {
        toastFlow.value = null
    }

    fun importConfig(uri: Uri) {
        val error = store.importConfig(uri)
        if (error != null) {
            toastFlow.value = error
        } else {
            reload()
            toastFlow.value = "boss_clicker.json импортирован"
        }
    }

    fun importToken(uri: Uri) {
        val error = store.importToken(uri)
        if (error != null) {
            toastFlow.value = error
        } else {
            refreshSetup()
            toastFlow.value = "Ключ игры сохранён"
        }
    }

    fun importTelegramJson(uri: Uri) {
        val error = store.importTelegramJson(uri)
        if (error != null) toastFlow.value = error
        else {
            refreshSetup()
            toastFlow.value = "telegram.json сохранён"
        }
    }

    fun saveTelegramFields(fields: TelegramFields) {
        val error = store.saveTelegramFields(fields.apiId, fields.apiHash, fields.phone, fields.bot)
        if (error != null) toastFlow.value = error
        else {
            refreshSetup()
            toastFlow.value = "Данные Telegram сохранены"
        }
    }

    fun saveTelegramJsonText(text: String) {
        val error = store.saveTelegramJsonText(text)
        if (error != null) toastFlow.value = error
        else {
            refreshSetup()
            toastFlow.value = "telegram.json сохранён"
        }
    }

    fun saveGameTokenText(text: String) {
        val error = store.saveGameTokenText(text)
        if (error != null) toastFlow.value = error
        else {
            refreshSetup()
            toastFlow.value = "Ключ игры сохранён"
        }
    }

    fun saveInitDataText(text: String) {
        val error = store.saveInitDataText(text)
        if (error != null) toastFlow.value = error
        else {
            refreshSetup()
            toastFlow.value = "init_data сохранён"
        }
    }

    fun importConfigText(text: String) {
        val error = store.importConfigText(text)
        if (error != null) toastFlow.value = error
        else {
            reload()
            toastFlow.value = "Конфиг сохранён"
        }
    }

    fun importDatabaseText(text: String) {
        val error = store.importDatabaseText(text)
        if (error != null) toastFlow.value = error
        else {
            reload()
            toastFlow.value = "База боссов сохранена"
        }
    }

    fun importWorks(uri: Uri) {
        val error = store.importWorks(uri)
        if (error != null) {
            toastFlow.value = error
        } else {
            reload()
            toastFlow.value = "works.json импортирован"
        }
    }

    fun importDatabase(uri: Uri) {
        val error = store.importDatabase(uri)
        if (error != null) {
            toastFlow.value = error
        } else {
            reload()
            toastFlow.value = "boss_drops.json импортирован"
        }
    }

    fun setWorkEnabled(id: Int, enabled: Boolean) {
        store.setWorkEnabled(id, enabled)
        worksFlow.value = groupWorks(store.works)
    }

    fun setBefriend(value: Boolean) {
        store.setBefriend(value)
        settingsFlow.value = store.settings
    }

    private fun refreshPlayer() {
        val app = getApplication<Application>()
        try {
            val token = BotEngine.freshToken(app)
            if (token.isBlank()) {
                if (PlayerBoard.card.value.level == null) {
                    PlayerBoard.publish(PlayerCard(message = "Нет сессии Telegram"))
                }
                return
            }
            val me = GameApi(token, { BotEngine.renewToken(app) }, { false }).obj("GET", "/api/me")
            parseStatProgressFromMe(me)?.let { store.writeStatProgress(it) }
            PlayerBoard.publish(readPlayer(me))
        } catch (_: Exception) {
            val known = PlayerBoard.card.value
            if (known.level == null && known.gold == null) {
                PlayerBoard.publish(PlayerCard(message = "Не прочитал персонажа"))
            }
        }
    }

    fun scanWorksNow() = scanCatalog(scanningWorksFlow) {
        scanWorks(getApplication())
    }

    fun refreshStashNow(announce: Boolean = true) = scanCatalog(scanningStashFlow, announce) {
        refreshStash(getApplication())
    }

    fun scanBossesNow() = scanCatalog(scanningBossesFlow) {
        scanBosses(getApplication())
    }

    fun scanGearNow() = scanCatalog(scanningGearFlow) {
        scanGear(getApplication())
    }

    private fun scanCatalog(
        flag: kotlinx.coroutines.flow.MutableStateFlow<Boolean>,
        announce: Boolean = true,
        job: () -> String,
    ) {
        if (flag.value) return
        flag.value = true
        viewModelScope.launch(Dispatchers.IO) {
            val line = try {
                job()
            } catch (error: Exception) {
                error.message ?: "Скан не завершился"
            }
            withContext(Dispatchers.Main) {
                reload()
                if (announce || !line.startsWith("Заначки:")) toastFlow.value = line
                flag.value = false
            }
        }
    }

    fun setGearPicked(kind: String, id: Int, picked: Boolean) {
        store.setGearPicked(kind, id, picked)
        gearFlow.value = store.gear
    }

    fun setUpgradeCurrency(kind: String, currency: String) {
        store.setUpgradeCurrency(kind, currency)
        gearFlow.value = store.gear
        upgradeWeaponCurrencyFlow.value = store.upgradeWeaponCurrency
        upgradePetCurrencyFlow.value = store.upgradePetCurrency
    }

    fun setMutagens(enabled: Boolean, targets: Map<String, Int>) {
        store.setMutagens(enabled, targets)
        mutagenOnFlow.value = store.mutagensEnabled
        mutagenTargetsFlow.value = store.mutagenTargets
    }

    fun setDiceSettings(value: DiceSettings) {
        store.setDiceSettings(value)
        diceFlow.value = store.diceSettings
    }

    fun setStatUpgrades(value: StatUpgradeSettings) {
        store.setStatUpgrades(value)
        statUpgradesFlow.value = store.statUpgrades
    }

    fun setPvpSettings(value: PvpSettings) {
        store.setPvpSettings(value)
        pvpFlow.value = store.pvpSettings
    }

    fun reloadStatProgress() {
        store.refreshStatProgress()
        statProgressFlow.value = store.statProgress
    }

    fun fetchStatProgressFromServer() = viewModelScope.launch(Dispatchers.IO) {
        try {
            val token = BotEngine.freshToken(getApplication())
            if (token.isBlank()) {
                toastFlow.value = "Нет сессии — импортируй ключ или Telegram"
                return@launch
            }
            val me = GameApi(token, { BotEngine.renewToken(getApplication()) }, { false }).obj("GET", "/api/me")
            val snapshot = parseStatProgressFromMe(me)
            if (snapshot == null) {
                withContext(Dispatchers.Main) {
                    reloadStatProgress()
                    toastFlow.value = "Лимиты в /api/me нет — запусти бота с прокачкой статов"
                }
                return@launch
            }
            store.writeStatProgress(snapshot)
            withContext(Dispatchers.Main) {
                statProgressFlow.value = store.statProgress
                toastFlow.value = "Счётчики статов обновлены"
            }
        } catch (error: Exception) {
            withContext(Dispatchers.Main) {
                toastFlow.value = error.message ?: "Не удалось обновить счётчики"
            }
        }
    }

    fun updateBoss(row: BossRow) {
        store.updateBoss(row.id, row.enabled, row.approach, row.invite, row.stop)
        floorsFlow.value = groupBosses(store.rows)
    }

    fun updateSettings(value: GlobalSettings) {
        store.updateSettings(value)
        settingsFlow.value = store.settings
    }

    fun startBot() {
        reload()
        if (queueCount == 0) {
            val text = "Сначала включи «В очереди» у босса и нажми Сохранить"
            EngineBridge.postLog("Main", text)
            toastFlow.value = text
            return
        }
        if (!hasGameAuthSetup(getApplication<Application>().filesDir)) {
            val text = "В Настройках укажи Telegram (api_id, api_hash) или вставь ключ игры"
            EngineBridge.postLog("Main", text)
            toastFlow.value = text
            return
        }
        EngineBridge.postLog("Main", "Старт… Оставь приложение на экране, если Telegram попросит код")
        BotService.start(getApplication())
        toastFlow.value = "Служба запущена — смотри журнал ниже"
    }

    fun stopBot() {
        BotService.stop(getApplication())
        toastFlow.value = "Бот остановлен"
    }
}
