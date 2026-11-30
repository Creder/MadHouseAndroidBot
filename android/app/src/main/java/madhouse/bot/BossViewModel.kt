package madhouse.bot

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import madhouse.bot.auth.hasGameAuthSetup
import madhouse.bot.data.BattleSnapshot
import madhouse.bot.data.BossRow
import madhouse.bot.data.BossStashLink
import madhouse.bot.data.BossStore
import madhouse.bot.data.BossUiState
import madhouse.bot.data.DiceSettings
import madhouse.bot.data.FloorGroup
import madhouse.bot.data.GearItem
import madhouse.bot.data.GlobalSettings
import madhouse.bot.data.PvpSettings
import madhouse.bot.data.SetupSnapshot
import madhouse.bot.data.StashSet
import madhouse.bot.data.StatUpgradeProgress
import madhouse.bot.data.StatUpgradeSettings
import madhouse.bot.data.TelegramFields
import madhouse.bot.data.WorkFloor
import madhouse.bot.data.groupBosses
import madhouse.bot.data.groupWorks
import madhouse.bot.engine.BotEngine
import madhouse.bot.engine.EngineBridge
import madhouse.bot.engine.LogChannel
import madhouse.bot.engine.domain.PlayerBoard
import madhouse.bot.engine.domain.PlayerCard
import madhouse.bot.engine.domain.parseStatProgressFromMe
import madhouse.bot.engine.domain.readPlayer
import madhouse.bot.engine.domain.refreshStash
import madhouse.bot.engine.domain.scanBosses
import madhouse.bot.engine.domain.scanGear
import madhouse.bot.engine.domain.scanWorks
import madhouse.bot.engine.network.GameApi
import madhouse.bot.service.BotService
import madhouse.bot.ui.BossCatalogScanner

class BossViewModel(application: Application) : AndroidViewModel(application) {
    private val store = BossStore(application.applicationContext)

    private val _uiState = MutableStateFlow(BossUiState())
    val uiState: StateFlow<BossUiState> = _uiState.asStateFlow()

    private val scanningWorksFlow = MutableStateFlow(false)
    private val scanningStashFlow = MutableStateFlow(false)
    private val scanningBossesFlow = MutableStateFlow(false)
    private val scanningGearFlow = MutableStateFlow(false)
    private val toastFlow = MutableStateFlow<String?>(null)

    val floors: StateFlow<List<FloorGroup>> = uiState
        .map { it.floors }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val works: StateFlow<List<WorkFloor>> = uiState
        .map { it.works }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val stashSets: StateFlow<List<StashSet>> = uiState
        .map { it.stashSets }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val stashLinks: StateFlow<List<BossStashLink>> = uiState
        .map { it.stashLinks }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val mutagensEnabled: StateFlow<Boolean> = uiState
        .map { it.mutagensEnabled }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)
    val mutagenTargets: StateFlow<Map<String, Int>> = uiState
        .map { it.mutagenTargets }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())
    val gear: StateFlow<List<GearItem>> = uiState
        .map { it.gear }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val upgradeWeaponCurrency: StateFlow<String> = uiState
        .map { it.upgradeWeaponCurrency }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), "gold")
    val upgradePetCurrency: StateFlow<String> = uiState
        .map { it.upgradePetCurrency }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), "gold")
    val scanningWorks: StateFlow<Boolean> = scanningWorksFlow
    val scanningStash: StateFlow<Boolean> = scanningStashFlow
    val scanningBosses: StateFlow<Boolean> = scanningBossesFlow
    val scanningGear: StateFlow<Boolean> = scanningGearFlow
    val settings: StateFlow<GlobalSettings> = uiState
        .map { it.settings }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), GlobalSettings())
    val message: StateFlow<String?> = uiState
        .map { it.message }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    val battle: StateFlow<BattleSnapshot> = EngineBridge.battle
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), BattleSnapshot())
    val mainLog: StateFlow<List<String>> = EngineBridge.logs
        .map { rows ->
            rows
                .filter { it.first == LogChannel.Main || it.first == LogChannel.Friend }
                .map { (channel, text) ->
                    if (channel == LogChannel.Friend) "Друзья: $text" else text
                }
                .takeLast(80)
        }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val bossLog: StateFlow<List<String>> = EngineBridge.logs
        .map { rows ->
            rows
                .filter { it.first == LogChannel.Battle || it.first == LogChannel.Drop }
                .map { (channel, text) ->
                    if (channel == LogChannel.Drop) "Награда: $text" else text
                }
                .takeLast(80)
        }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val workLog: StateFlow<List<String>> = EngineBridge.logs
        .map { rows -> rows.filter { it.first == LogChannel.Work }.map { it.second }.takeLast(40) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val mutagenLog: StateFlow<List<String>> = EngineBridge.logs
        .map { rows -> rows.filter { it.first == LogChannel.Mutagen }.map { it.second }.takeLast(40) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val gearLog: StateFlow<List<String>> = EngineBridge.logs
        .map { rows -> rows.filter { it.first == LogChannel.Gear }.map { it.second }.takeLast(40) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val diceLog: StateFlow<List<String>> = EngineBridge.logs
        .map { rows -> rows.filter { it.first == LogChannel.Dice }.map { it.second }.takeLast(40) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val pvpLog: StateFlow<List<String>> = EngineBridge.logs
        .map { rows -> rows.filter { it.first == LogChannel.Pvp }.map { it.second }.takeLast(40) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val sessionDrops: StateFlow<List<String>> = EngineBridge.sessionDrops
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val diceSettings: StateFlow<DiceSettings> = uiState
        .map { it.diceSettings }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), DiceSettings())
    val statUpgrades: StateFlow<StatUpgradeSettings> = uiState
        .map { it.statUpgrades }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), StatUpgradeSettings())
    val statProgress: StateFlow<StatUpgradeProgress> = uiState
        .map { it.statProgress }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), StatUpgradeProgress())
    val pvpSettings: StateFlow<PvpSettings> = uiState
        .map { it.pvpSettings }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), PvpSettings())
    val setup: StateFlow<SetupSnapshot> = uiState
        .map { it.setup }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SetupSnapshot())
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

    private lateinit var catalogScanner: BossCatalogScanner

    init {
        catalogScanner = BossCatalogScanner(
            scope = viewModelScope,
            application = getApplication(),
            reload = { reload() },
            onToast = { toastFlow.value = it },
        )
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
                        _uiState.update { it.copy(floors = groupBosses(store.rows)) }
                    }
                    if (store.refreshWorks()) {
                        _uiState.update { it.copy(works = groupWorks(store.works)) }
                    }
                    if (store.refreshStashLinks()) {
                        _uiState.update { it.copy(stashLinks = store.stashLinks) }
                    }
                    if (store.refreshGear()) {
                        _uiState.update { it.copy(gear = store.gear) }
                    }
                    if (store.refreshStatProgress()) {
                        _uiState.update { it.copy(statProgress = store.statProgress) }
                    }
                    if (store.refreshDicePaidCount()) {
                        _uiState.update { it.copy(diceSettings = store.diceSettings) }
                    }
                }
                wasRunning = running
                delay(2_000)
            }
        }
    }

    fun reload() {
        store.reload()
        syncFromStore()
    }

    private fun syncFromStore(setup: SetupSnapshot? = null) {
        _uiState.value = BossUiState(
            floors = groupBosses(store.rows),
            works = groupWorks(store.works),
            stashSets = store.stashSets,
            stashLinks = store.stashLinks,
            mutagensEnabled = store.mutagensEnabled,
            mutagenTargets = store.mutagenTargets,
            gear = store.gear,
            upgradeWeaponCurrency = store.upgradeWeaponCurrency,
            upgradePetCurrency = store.upgradePetCurrency,
            diceSettings = store.diceSettings,
            statUpgrades = store.statUpgrades,
            statProgress = store.statProgress,
            pvpSettings = store.pvpSettings,
            settings = store.settings,
            message = store.message,
            setup = setup ?: store.readSetupSnapshot(),
        )
    }

    private fun refreshSetup() {
        _uiState.update { it.copy(setup = store.readSetupSnapshot()) }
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
        _uiState.update { it.copy(works = groupWorks(store.works)) }
    }

    fun setBefriend(value: Boolean) {
        store.setBefriend(value)
        _uiState.update { it.copy(settings = store.settings) }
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

    fun scanWorksNow() = catalogScanner.run(scanningWorksFlow) {
        scanWorks(getApplication())
    }

    fun refreshStashNow(announce: Boolean = true) = catalogScanner.run(scanningStashFlow, announce) {
        refreshStash(getApplication())
    }

    fun scanBossesNow() = catalogScanner.run(scanningBossesFlow) {
        scanBosses(getApplication())
    }

    fun scanGearNow() = catalogScanner.run(scanningGearFlow) {
        scanGear(getApplication())
    }

    fun setGearPicked(kind: String, id: Int, picked: Boolean) {
        store.setGearPicked(kind, id, picked)
        _uiState.update { it.copy(gear = store.gear) }
    }

    fun setUpgradeCurrency(kind: String, currency: String) {
        store.setUpgradeCurrency(kind, currency)
        _uiState.update {
            it.copy(
                gear = store.gear,
                upgradeWeaponCurrency = store.upgradeWeaponCurrency,
                upgradePetCurrency = store.upgradePetCurrency,
            )
        }
    }

    fun setMutagens(enabled: Boolean, targets: Map<String, Int>) {
        store.setMutagens(enabled, targets)
        _uiState.update {
            it.copy(
                mutagensEnabled = store.mutagensEnabled,
                mutagenTargets = store.mutagenTargets,
            )
        }
    }

    fun setDiceSettings(value: DiceSettings) {
        store.setDiceSettings(value)
        _uiState.update { it.copy(diceSettings = store.diceSettings) }
    }

    fun setStatUpgrades(value: StatUpgradeSettings) {
        store.setStatUpgrades(value)
        _uiState.update { it.copy(statUpgrades = store.statUpgrades) }
    }

    fun setPvpSettings(value: PvpSettings) {
        store.setPvpSettings(value)
        _uiState.update { it.copy(pvpSettings = store.pvpSettings) }
    }

    fun reloadStatProgress() {
        store.refreshStatProgress()
        _uiState.update { it.copy(statProgress = store.statProgress) }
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
                _uiState.update { it.copy(statProgress = store.statProgress) }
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
        _uiState.update { it.copy(floors = groupBosses(store.rows)) }
    }

    fun updateSettings(value: GlobalSettings) {
        store.updateSettings(value)
        _uiState.update { it.copy(settings = store.settings) }
    }

    fun startBot() {
        reload()
        if (queueCount == 0) {
            val text = "Сначала включи «В очереди» у босса и нажми Сохранить"
            EngineBridge.postLog(LogChannel.Main, text)
            toastFlow.value = text
            return
        }
        if (!hasGameAuthSetup(getApplication<Application>().filesDir)) {
            val text = "В Настройках укажи Telegram (api_id, api_hash) или вставь ключ игры"
            EngineBridge.postLog(LogChannel.Main, text)
            toastFlow.value = text
            return
        }
        EngineBridge.postLog(LogChannel.Main, "Старт… Оставь приложение на экране, если Telegram попросит код")
        BotService.start(getApplication())
        toastFlow.value = "Служба запущена — смотри журнал ниже"
    }

    fun stopBot() {
        BotService.stop(getApplication())
        toastFlow.value = "Бот остановлен"
    }
}