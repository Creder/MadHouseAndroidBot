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
import madhouse.bot.data.BossStore
import madhouse.bot.data.BossUiState
import madhouse.bot.data.DiceSettings
import madhouse.bot.event.EventFightSettings
import madhouse.bot.event.EventSnapshot
import madhouse.bot.data.GlobalSettings
import madhouse.bot.data.HospitalBossCatalog
import madhouse.bot.data.HospitalBossPick
import madhouse.bot.data.HospitalCraftPick
import madhouse.bot.data.HospitalCrewPick
import madhouse.bot.data.HospitalSnapshot
import madhouse.bot.data.normalizeHospitalDamage
import madhouse.bot.data.normalizeStop
import madhouse.bot.data.MutagenChestCard
import madhouse.bot.data.PvpEnergy
import madhouse.bot.data.PokerSettings
import madhouse.bot.data.PvpSettings
import madhouse.bot.data.SetupSnapshot
import madhouse.bot.data.StatUpgradeSettings
import madhouse.bot.data.TelegramFields
import madhouse.bot.data.groupBosses
import madhouse.bot.data.groupWorks
import madhouse.bot.engine.BotEngine
import madhouse.bot.engine.EngineRuntime
import madhouse.bot.engine.LogChannel
import madhouse.bot.engine.domain.PlayerCard
import madhouse.bot.engine.domain.parseStatProgressFromMe
import madhouse.bot.engine.domain.loadMutagenChests
import madhouse.bot.engine.domain.logDice
import madhouse.bot.engine.domain.ensureHospitalCatalog
import madhouse.bot.engine.domain.loadHospitalBosses
import madhouse.bot.engine.domain.publishHospital
import madhouse.bot.event.publishEvent
import madhouse.bot.engine.domain.publishHospitalBosses
import madhouse.bot.engine.domain.logMutagen
import madhouse.bot.engine.domain.logPoker
import madhouse.bot.engine.network.GameApi
import madhouse.bot.engine.domain.readPlayer
import madhouse.bot.engine.domain.refreshStash
import madhouse.bot.engine.domain.scanBosses
import madhouse.bot.engine.domain.scanGear
import madhouse.bot.engine.domain.scanWorks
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
    private val scanningHospitalFlow = MutableStateFlow(false)
    private val scanningEventFlow = MutableStateFlow(false)
    private val toastFlow = MutableStateFlow<String?>(null)

    val scanningWorks: StateFlow<Boolean> = scanningWorksFlow
    val scanningStash: StateFlow<Boolean> = scanningStashFlow
    val scanningBosses: StateFlow<Boolean> = scanningBossesFlow
    val scanningGear: StateFlow<Boolean> = scanningGearFlow
    val scanningHospital: StateFlow<Boolean> = scanningHospitalFlow
    val scanningEvent: StateFlow<Boolean> = scanningEventFlow

    val battle: StateFlow<BattleSnapshot> = EngineRuntime.bridge.battle
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), BattleSnapshot())
    val mainLog: StateFlow<List<String>> = EngineRuntime.bridge.logs
        .map { rows ->
            rows
                .filter { it.first == LogChannel.Main || it.first == LogChannel.Friend }
                .map { (channel, text) ->
                    if (channel == LogChannel.Friend) "Друзья: $text" else text
                }
                .takeLast(80)
        }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val bossLog: StateFlow<List<String>> = EngineRuntime.bridge.logs
        .map { rows ->
            rows
                .filter { it.first == LogChannel.Battle || it.first == LogChannel.Drop }
                .map { (channel, text) ->
                    if (channel == LogChannel.Drop) "Награда: $text" else text
                }
                .takeLast(80)
        }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val workLog: StateFlow<List<String>> = EngineRuntime.bridge.logs
        .map { rows -> rows.filter { it.first == LogChannel.Work }.map { it.second }.takeLast(40) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val mutagenLog: StateFlow<List<String>> = EngineRuntime.bridge.logs
        .map { rows -> rows.filter { it.first == LogChannel.Mutagen }.map { it.second }.takeLast(40) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val weaponLog: StateFlow<List<String>> = EngineRuntime.bridge.logs
        .map { rows -> rows.filter { it.first == LogChannel.Weapon }.map { it.second }.takeLast(40) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val petLog: StateFlow<List<String>> = EngineRuntime.bridge.logs
        .map { rows -> rows.filter { it.first == LogChannel.Pet }.map { it.second }.takeLast(40) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val statLog: StateFlow<List<String>> = EngineRuntime.bridge.logs
        .map { rows -> rows.filter { it.first == LogChannel.Stat }.map { it.second }.takeLast(40) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val diceLog: StateFlow<List<String>> = EngineRuntime.bridge.logs
        .map { rows -> rows.filter { it.first == LogChannel.Dice }.map { it.second }.takeLast(40) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val pokerLog: StateFlow<List<String>> = EngineRuntime.bridge.logs
        .map { rows -> rows.filter { it.first == LogChannel.Poker }.map { it.second }.takeLast(40) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val diceRewards = EngineRuntime.casino.diceRewards
    val pokerRewards = EngineRuntime.casino.pokerRewards
    val pokerChipPrice = EngineRuntime.casino.chipPrice
    val pvpLog: StateFlow<List<String>> = EngineRuntime.bridge.logs
        .map { rows -> rows.filter { it.first == LogChannel.Pvp }.map { it.second }.takeLast(40) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val hospitalLog: StateFlow<List<String>> = EngineRuntime.bridge.logs
        .map { rows -> rows.filter { it.first == LogChannel.Hospital }.map { it.second }.takeLast(120) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val hospitalCraftLog: StateFlow<List<String>> = EngineRuntime.bridge.logs
        .map { rows -> rows.filter { it.first == LogChannel.HospitalCraft }.map { it.second }.takeLast(120) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val hospitalCrewLog: StateFlow<List<String>> = EngineRuntime.bridge.logs
        .map { rows -> rows.filter { it.first == LogChannel.HospitalCrew }.map { it.second }.takeLast(120) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val hospitalFightLog: StateFlow<List<String>> = EngineRuntime.bridge.logs
        .map { rows -> rows.filter { it.first == LogChannel.HospitalFight }.map { it.second }.takeLast(120) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val hospitalBuildLog: StateFlow<List<String>> = EngineRuntime.bridge.logs
        .map { rows -> rows.filter { it.first == LogChannel.HospitalBuild }.map { it.second }.takeLast(120) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val sessionKills: StateFlow<Map<Int, Int>> = EngineRuntime.bridge.sessionKills
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())
    val hospitalSessionKills: StateFlow<Map<Int, Int>> = EngineRuntime.hospital.sessionKills
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())
    val hospital: StateFlow<HospitalSnapshot> = EngineRuntime.hospital.snapshot
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), HospitalSnapshot())
    val hospitalBosses: StateFlow<HospitalBossCatalog> = EngineRuntime.hospital.bosses
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), HospitalBossCatalog())
    val sessionDrops: StateFlow<List<String>> = EngineRuntime.bridge.sessionDrops
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val hospitalDrops: StateFlow<List<String>> = EngineRuntime.bridge.hospitalDrops
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val hospitalFight: StateFlow<String> = EngineRuntime.hospital.fightStatus
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), "")
    val eventLog: StateFlow<List<String>> = EngineRuntime.bridge.logs
        .map { rows -> rows.filter { it.first == LogChannel.Event }.map { it.second }.takeLast(120) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val event: StateFlow<EventSnapshot> = EngineRuntime.event.snapshot
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), EventSnapshot())
    val eventFight: StateFlow<String> = EngineRuntime.event.fightStatus
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), "")
    val eventSessionKills: StateFlow<Int> = EngineRuntime.event.sessionKills
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0)
    val player: StateFlow<PlayerCard> = EngineRuntime.player.card
    val mutagenChests: StateFlow<List<MutagenChestCard>> = EngineRuntime.chests.cards
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val pvpEnergy: StateFlow<PvpEnergy?> = EngineRuntime.combat.pvpEnergy
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    val engineRunning: StateFlow<Boolean> = EngineRuntime.bridge.engineRunning
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)
    val engineActivity: StateFlow<String> = EngineRuntime.bridge.activity
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), "Стоит")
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
        viewModelScope.launch {
            EngineRuntime.bridge.dropsChanged.collect {
                if (store.refreshProgress() || store.refreshQueue()) {
                    _uiState.update { it.copy(floors = groupBosses(store.rows)) }
                }
            }
        }
        viewModelScope.launch(Dispatchers.IO) {
            while (isActive) {
                refreshPlayer()
                refreshCombatHub()
                delay(20_000)
            }
        }
        viewModelScope.launch {
            var wasRunning = false
            while (isActive) {
                val running = EngineRuntime.bridge.engineRunning.value
                if (running || wasRunning) {
                    if (store.refreshProgress() || store.refreshQueue()) {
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
                    if (store.refreshPokerPaidCount()) {
                        _uiState.update { it.copy(pokerSettings = store.pokerSettings) }
                    }
                    if (store.refreshHospitalCraft()) {
                        _uiState.update {
                            it.copy(hospitalCraft = store.hospitalCraft, eventFight = store.eventFight)
                        }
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
            pokerSettings = store.pokerSettings,
            statUpgrades = store.statUpgrades,
            statProgress = store.statProgress,
            pvpSettings = store.pvpSettings,
            hospitalCraft = store.hospitalCraft,
            eventFight = store.eventFight,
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
                if (EngineRuntime.player.card.value.level == null) {
                    EngineRuntime.player.publish(PlayerCard(message = "Нет сессии Telegram"))
                }
                return
            }
            val me = GameApi(token, { BotEngine.renewToken(app) }, { false }).obj("GET", "/api/me")
            parseStatProgressFromMe(me)?.let { store.writeStatProgress(it) }
            EngineRuntime.player.publish(readPlayer(me))
        } catch (_: Exception) {
            val known = EngineRuntime.player.card.value
            if (known.level == null && known.gold == null) {
                EngineRuntime.player.publish(PlayerCard(message = "Не прочитал персонажа"))
            }
        }
    }

    private fun refreshCombatHub() {
        val app = getApplication<Application>()
        try {
            val token = BotEngine.freshToken(app)
            if (token.isBlank()) return
            val hub = GameApi(token, { BotEngine.renewToken(app) }, { false }).obj("GET", "/api/combat")
            EngineRuntime.combat.noteCombatHub(hub)
            val rating = hub.optInt("combatRating", 0)
            if (rating > 0) {
                EngineRuntime.player.noteCombatRating(rating.toLong())
            }
        } catch (_: Exception) {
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

    fun refreshMutagenChests() {
        val app = getApplication<Application>()
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val token = BotEngine.freshToken(app)
                if (token.isBlank()) return@launch
                val api = GameApi(token, { BotEngine.renewToken(app) }, { false })
                EngineRuntime.chests.publish(loadMutagenChests(api))
            } catch (error: Exception) {
                logMutagen("Ящики: ${error.message ?: error.javaClass.simpleName}")
            }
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

    fun setPokerSettings(value: PokerSettings) {
        store.setPokerSettings(value)
        _uiState.update { it.copy(pokerSettings = store.pokerSettings) }
    }

    fun refreshCasinoCatalog() {
        val app = getApplication<Application>()
        viewModelScope.launch(Dispatchers.IO) {
            val token = BotEngine.freshToken(app)
            if (token.isBlank()) return@launch
            val api = GameApi(token, { BotEngine.renewToken(app) }, { false })
            try {
                EngineRuntime.casino.publishDice(api.obj("GET", "/api/dice-game"))
            } catch (error: Exception) {
                logDice("Кости: таблица наград — ${error.message ?: error.javaClass.simpleName}")
            }
            try {
                EngineRuntime.casino.publishPoker(api.obj("GET", "/api/poker-game"))
            } catch (error: Exception) {
                logPoker("Покер: таблица наград — ${error.message ?: error.javaClass.simpleName}")
            }
        }
    }

    fun setStatUpgrades(value: StatUpgradeSettings) {
        store.setStatUpgrades(value)
        _uiState.update { it.copy(statUpgrades = store.statUpgrades) }
    }

    fun setPvpSettings(value: PvpSettings) {
        store.setPvpSettings(value)
        _uiState.update { it.copy(pvpSettings = store.pvpSettings) }
    }

    fun setEventFight(value: EventFightSettings) {
        store.setEventFight(value)
        _uiState.update { it.copy(eventFight = store.eventFight) }
    }

    fun refreshEvent() {
        if (scanningEventFlow.value) return
        val app = getApplication<Application>()
        viewModelScope.launch(Dispatchers.IO) {
            scanningEventFlow.value = true
            try {
                val token = BotEngine.freshToken(app)
                if (token.isBlank()) {
                    withContext(Dispatchers.Main) {
                        toastFlow.value = "Нет сессии — импортируй ключ или Telegram"
                    }
                    return@launch
                }
                val api = GameApi(token, { BotEngine.renewToken(app) }, { false })
                publishEvent(api, app.filesDir)
                withContext(Dispatchers.Main) { toastFlow.value = "Эвент обновлён" }
            } catch (error: Exception) {
                withContext(Dispatchers.Main) {
                    toastFlow.value = error.message ?: "Эвент не прочитал"
                }
            } finally {
                scanningEventFlow.value = false
            }
        }
    }

    fun setHospitalProduct(id: String, pick: HospitalCraftPick) {
        store.setHospitalCraft(store.hospitalCraft.with(id, pick))
        _uiState.update { it.copy(hospitalCraft = store.hospitalCraft) }
    }

    fun setHospitalCrew(index: Int, pick: HospitalCrewPick) {
        store.setHospitalCraft(store.hospitalCraft.withCrew(index, pick))
        _uiState.update { it.copy(hospitalCraft = store.hospitalCraft) }
    }

    fun setHospitalFight(damagePercent: Int) {
        val next = store.hospitalCraft.fights.copy(
            damagePercent = normalizeHospitalDamage(damagePercent),
        )
        store.setHospitalCraft(store.hospitalCraft.withFights(next))
        _uiState.update { it.copy(hospitalCraft = store.hospitalCraft) }
    }

    fun setHospitalBoostShock(enabled: Boolean) {
        val next = store.hospitalCraft.fights.copy(boostShock = enabled)
        store.setHospitalCraft(store.hospitalCraft.withFights(next))
        _uiState.update { it.copy(hospitalCraft = store.hospitalCraft) }
    }

    fun setHospitalBoostMedicine(enabled: Boolean) {
        val next = store.hospitalCraft.fights.copy(boostMedicine = enabled)
        store.setHospitalCraft(store.hospitalCraft.withFights(next))
        _uiState.update { it.copy(hospitalCraft = store.hospitalCraft) }
    }

    fun setHospitalBoss(id: Int, pick: HospitalBossPick) {
        val invite = if (pick.invite == "all" || pick.invite == "clan") pick.invite else "none"
        val safe = pick.copy(
            approach = if (pick.approach == "solo") "solo" else "invites",
            invite = invite,
            stop = normalizeStop(pick.stop),
        )
        store.setHospitalCraft(store.hospitalCraft.withBoss(id, safe))
        _uiState.update { it.copy(hospitalCraft = store.hospitalCraft) }
    }

    fun scanHospitalBosses() {
        if (scanningHospitalFlow.value) return
        val app = getApplication<Application>()
        viewModelScope.launch(Dispatchers.IO) {
            scanningHospitalFlow.value = true
            try {
                val token = BotEngine.freshToken(app)
                if (token.isBlank()) {
                    withContext(Dispatchers.Main) {
                        toastFlow.value = "Нет сессии — импортируй ключ или Telegram"
                    }
                    return@launch
                }
                val api = GameApi(token, { BotEngine.renewToken(app) }, { false })
                publishHospitalBosses(loadHospitalBosses(api))
                withContext(Dispatchers.Main) { toastFlow.value = "Боссы лечебницы обновлены" }
            } catch (error: Exception) {
                withContext(Dispatchers.Main) {
                    toastFlow.value = error.message ?: "Боссв лечебницы не прочитал"
                }
            } finally {
                scanningHospitalFlow.value = false
            }
        }
    }

    fun refreshHospital() {
        if (scanningHospitalFlow.value) return
        val app = getApplication<Application>()
        viewModelScope.launch(Dispatchers.IO) {
            scanningHospitalFlow.value = true
            try {
                val token = BotEngine.freshToken(app)
                if (token.isBlank()) {
                    withContext(Dispatchers.Main) {
                        toastFlow.value = "Нет сессии — импортируй ключ или Telegram"
                    }
                    return@launch
                }
                val api = GameApi(token, { BotEngine.renewToken(app) }, { false })
                val state = api.obj("GET", "/api/clan-hub/state")
                ensureHospitalCatalog(
                    api,
                    (state.optJSONObject("state") ?: state).opt("catalogVersion")?.toString()?.trim().orEmpty(),
                )
                publishHospital(state)
                withContext(Dispatchers.Main) { toastFlow.value = "Комнаты лечебницы обновлены" }
            } catch (error: Exception) {
                withContext(Dispatchers.Main) {
                    toastFlow.value = error.message ?: "Лечебницу не прочитал"
                }
            } finally {
                scanningHospitalFlow.value = false
            }
        }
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

    fun clearHospitalQueue() {
        val current = store.hospitalCraft
        val had = current.fights.bosses.count { it.value.enabled }
        if (had == 0) return
        val cleared = current.fights.bosses.mapValues { (_, pick) -> pick.copy(enabled = false) }
        store.setHospitalCraft(current.withFights(current.fights.copy(bosses = cleared)))
        _uiState.update { it.copy(hospitalCraft = store.hospitalCraft) }
        toastFlow.value = "Очередь лечебницы сброшена ($had)"
    }

    fun clearBossQueue() {
        val had = queueCount
        if (had == 0) return
        store.clearBossQueue()
        _uiState.update { it.copy(floors = groupBosses(store.rows)) }
        toastFlow.value = "Очередь сброшена ($had)"
    }

    fun updateSettings(value: GlobalSettings) {
        store.updateSettings(value)
        _uiState.update { it.copy(settings = store.settings) }
    }

    fun startBot() {
        reload()
        if (!hasGameAuthSetup(getApplication<Application>().filesDir)) {
            val text = "В Настройках укажи Telegram (api_id, api_hash) или вставь ключ игры"
            EngineRuntime.bridge.postLog(LogChannel.Main, text)
            toastFlow.value = text
            return
        }
        if (queueCount == 0) {
            EngineRuntime.bridge.postLog(
                LogChannel.Main,
                "Очередь боссов пуста — основной цикл будет ждать; лечебница и эвент работают, если включены",
            )
        }
        EngineRuntime.bridge.postLog(LogChannel.Main, "Старт… Оставь приложение на экране, если Telegram попросит код")
        BotService.start(getApplication())
        toastFlow.value = if (queueCount == 0) {
            "Служба запущена без очереди боссов"
        } else {
            "Служба запущена — смотри журнал ниже"
        }
    }

    fun stopBot() {
        BotService.stop(getApplication())
        toastFlow.value = "Бот остановлен"
    }
}