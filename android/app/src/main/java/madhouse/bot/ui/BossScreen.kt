package madhouse.bot.ui

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import madhouse.bot.BossViewModel
import madhouse.bot.auth.TelegramPromptBus
import madhouse.bot.data.BattleSnapshot
import madhouse.bot.data.BossRow
import madhouse.bot.data.GlobalSettings
import madhouse.bot.data.SetupSnapshot
import madhouse.bot.data.TelegramFields
import madhouse.bot.data.approachLabels
import madhouse.bot.data.inviteLabels
import madhouse.bot.data.allUniqueDropsCollected
import madhouse.bot.data.catalystLines
import madhouse.bot.data.dropLabel
import madhouse.bot.data.killsLine
import madhouse.bot.data.uniqueDropCountLine
import madhouse.bot.data.labelOf
import madhouse.bot.data.parseUsernames
import madhouse.bot.data.stopLabels
import madhouse.bot.ui.boss.BattleBar
import madhouse.bot.ui.boss.BossList
import madhouse.bot.ui.boss.BossSettingsSheet
import madhouse.bot.ui.boss.GlobalSettingsSheet
import madhouse.bot.ui.settings.SetupSheet
import madhouse.bot.ui.settings.TelegramLoginDialog
import madhouse.bot.ui.tabs.CharacterTab
import madhouse.bot.ui.tabs.CasinoTab
import madhouse.bot.ui.tabs.EventTab
import madhouse.bot.ui.tabs.GearTab
import madhouse.bot.ui.tabs.HospitalBossesTab
import madhouse.bot.ui.tabs.HospitalBuildTab
import madhouse.bot.ui.tabs.HospitalCraftTab
import madhouse.bot.ui.tabs.HospitalCrewsTab
import madhouse.bot.ui.tabs.HospitalLootTab
import madhouse.bot.ui.tabs.MutagenTab
import madhouse.bot.ui.tabs.PvpTab
import madhouse.bot.ui.tabs.SessionDropTab
import madhouse.bot.ui.tabs.StashTab
import madhouse.bot.ui.tabs.WorksTab

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BossScreen(viewModel: BossViewModel) {
    val ui by viewModel.uiState.collectAsStateWithLifecycle()
    val running by viewModel.running.collectAsStateWithLifecycle()
    val battle by viewModel.battle.collectAsStateWithLifecycle()
    val mainLog by viewModel.mainLog.collectAsStateWithLifecycle()
    val bossLog by viewModel.bossLog.collectAsStateWithLifecycle()
    val player by viewModel.player.collectAsStateWithLifecycle()
    val workLog by viewModel.workLog.collectAsStateWithLifecycle()
    val scanningWorks by viewModel.scanningWorks.collectAsStateWithLifecycle()
    val scanningStash by viewModel.scanningStash.collectAsStateWithLifecycle()
    val scanningBosses by viewModel.scanningBosses.collectAsStateWithLifecycle()
    val weaponLog by viewModel.weaponLog.collectAsStateWithLifecycle()
    val petLog by viewModel.petLog.collectAsStateWithLifecycle()
    val statLog by viewModel.statLog.collectAsStateWithLifecycle()
    val scanningGear by viewModel.scanningGear.collectAsStateWithLifecycle()
    val mutagenLog by viewModel.mutagenLog.collectAsStateWithLifecycle()
    val mutagenChests by viewModel.mutagenChests.collectAsStateWithLifecycle()
    val diceLog by viewModel.diceLog.collectAsStateWithLifecycle()
    val pokerLog by viewModel.pokerLog.collectAsStateWithLifecycle()
    val diceRewards by viewModel.diceRewards.collectAsStateWithLifecycle()
    val pokerRewards by viewModel.pokerRewards.collectAsStateWithLifecycle()
    val pokerChipPrice by viewModel.pokerChipPrice.collectAsStateWithLifecycle()
    val pvpLog by viewModel.pvpLog.collectAsStateWithLifecycle()
    val pvpEnergy by viewModel.pvpEnergy.collectAsStateWithLifecycle()
    val eventLog by viewModel.eventLog.collectAsStateWithLifecycle()
    val event by viewModel.event.collectAsStateWithLifecycle()
    val eventFight by viewModel.eventFight.collectAsStateWithLifecycle()
    val eventSessionKills by viewModel.eventSessionKills.collectAsStateWithLifecycle()
    val scanningEvent by viewModel.scanningEvent.collectAsStateWithLifecycle()
    val sessionDrops by viewModel.sessionDrops.collectAsStateWithLifecycle()
    val hospitalDrops by viewModel.hospitalDrops.collectAsStateWithLifecycle()
    val hospitalFight by viewModel.hospitalFight.collectAsStateWithLifecycle()
    val hospital by viewModel.hospital.collectAsStateWithLifecycle()
    val hospitalBosses by viewModel.hospitalBosses.collectAsStateWithLifecycle()
    val hospitalCraftLog by viewModel.hospitalCraftLog.collectAsStateWithLifecycle()
    val hospitalCrewLog by viewModel.hospitalCrewLog.collectAsStateWithLifecycle()
    val hospitalFightLog by viewModel.hospitalFightLog.collectAsStateWithLifecycle()
    val hospitalBuildLog by viewModel.hospitalBuildLog.collectAsStateWithLifecycle()
    val sessionKills by viewModel.sessionKills.collectAsStateWithLifecycle()
    val hospitalSessionKills by viewModel.hospitalSessionKills.collectAsStateWithLifecycle()
    val scanningHospital by viewModel.scanningHospital.collectAsStateWithLifecycle()
    val engineRunning by viewModel.engineRunning.collectAsStateWithLifecycle()
    val engineActivity by viewModel.engineActivity.collectAsStateWithLifecycle()
    val toast by viewModel.toast.collectAsStateWithLifecycle()
    val context = LocalContext.current

    var editedBoss by remember { mutableStateOf<BossRow?>(null) }
    var showGlobals by remember { mutableStateOf(false) }
    var showBattle by remember { mutableStateOf(false) }
    var showImports by remember { mutableStateOf(false) }

    val openConfig = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) viewModel.importConfig(uri)
    }
    val openDb = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) viewModel.importDatabase(uri)
    }
    val openToken = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) viewModel.importToken(uri)
    }
    val openTelegram = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) viewModel.importTelegramJson(uri)
    }
    val openWorks = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) viewModel.importWorks(uri)
    }
    val telegramPrompt by TelegramPromptBus.active.collectAsStateWithLifecycle()
    val notifyPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { _ -> }

    val floorExpanded = remember { mutableStateMapOf<Int, Boolean>() }
    var section by remember { mutableIntStateOf(0) }
    val pagerState = rememberPagerState(pageCount = { 10 })
    val hospitalPager = rememberPagerState(pageCount = { 5 })
    val hospitalFloorExpanded = remember { mutableStateMapOf<Int, Boolean>() }
    val scope = rememberCoroutineScope()
    val pages = listOf(
        "Персонаж", "Боссы", "Работенка", "Прокачка", "Заначки",
        "Катализаторы", "Казино", "PVP", "Эвент", "Дроп",
    )
    val hospitalPages = listOf("Создание", "Бригады", "Постройки", "Боссы", "Дроп")

    Scaffold(
        topBar = {
            Column {
                TopAppBar(
                    title = {
                        Column {
                            Text("MadHouse", style = MaterialTheme.typography.titleLarge)
                            Text(
                                engineStatusLine(running, engineRunning, engineActivity),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    },
                    actions = {
                        TextButton(onClick = { showImports = true }) {
                            Text("Настройки")
                        }
                    },
                )
                TabRow(selectedTabIndex = section) {
                    Tab(
                        selected = section == 0,
                        onClick = { section = 0 },
                        text = { Text("Игра") },
                    )
                    Tab(
                        selected = section == 1,
                        onClick = { section = 1 },
                        text = { Text("Лечебница") },
                    )
                }
                if (section == 0) {
                    ScrollableTabRow(selectedTabIndex = pagerState.currentPage, edgePadding = 8.dp) {
                        pages.forEachIndexed { index, title ->
                            Tab(
                                selected = pagerState.currentPage == index,
                                onClick = { scope.launch { pagerState.animateScrollToPage(index) } },
                                text = { Text(title) },
                            )
                        }
                    }
                } else {
                    ScrollableTabRow(selectedTabIndex = hospitalPager.currentPage, edgePadding = 8.dp) {
                        hospitalPages.forEachIndexed { index, title ->
                            Tab(
                                selected = hospitalPager.currentPage == index,
                                onClick = { scope.launch { hospitalPager.animateScrollToPage(index) } },
                                text = { Text(title) },
                            )
                        }
                    }
                }
            }
        },
        bottomBar = {
            if (section == 0 && pagerState.currentPage == 1) {
                BattleBar(
                    battle = battle,
                    myNickname = player.nickname,
                    expanded = showBattle,
                    onToggle = { showBattle = !showBattle },
                )
            }
        },
    ) { padding ->
        if (section == 1) {
            HorizontalPager(
                state = hospitalPager,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding),
            ) { page ->
                when (page) {
                    0 -> HospitalCraftTab(
                        settings = ui.hospitalCraft,
                        snapshot = hospital,
                        log = hospitalCraftLog,
                        refreshing = scanningHospital,
                        onRefresh = { viewModel.refreshHospital() },
                        onPick = viewModel::setHospitalProduct,
                    )
                    1 -> HospitalCrewsTab(
                        crews = ui.hospitalCraft.crews,
                        snapshot = hospital,
                        log = hospitalCrewLog,
                        refreshing = scanningHospital,
                        onRefresh = { viewModel.refreshHospital() },
                        onPick = viewModel::setHospitalCrew,
                    )
                    2 -> HospitalBuildTab(
                        snapshot = hospital,
                        log = hospitalBuildLog,
                        refreshing = scanningHospital,
                        onRefresh = { viewModel.refreshHospital() },
                    )
                    3 -> HospitalBossesTab(
                        settings = ui.hospitalCraft.fights,
                        catalog = hospitalBosses,
                        snapshot = hospital,
                        log = hospitalFightLog,
                        refreshing = scanningHospital,
                        onRefresh = { viewModel.scanHospitalBosses() },
                        onFight = viewModel::setHospitalFight,
                        onBoostShock = viewModel::setHospitalBoostShock,
                        onBoostMedicine = viewModel::setHospitalBoostMedicine,
                        onPick = viewModel::setHospitalBoss,
                        onClearQueue = viewModel::clearHospitalQueue,
                        fightLine = hospitalFight,
                        sessionKills = hospitalSessionKills,
                        floorExpanded = hospitalFloorExpanded,
                    )
                    else -> HospitalLootTab(hospitalDrops)
                }
            }
        } else HorizontalPager(
            state = pagerState,
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
        ) { page ->
            when (page) {
                0 -> CharacterTab(
                    card = player,
                    mainLog = mainLog,
                    running = running,
                    engineRunning = engineRunning,
                    engineActivity = engineActivity,
                    onStart = {
                        if (Build.VERSION.SDK_INT >= 33 &&
                            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS)
                            != android.content.pm.PackageManager.PERMISSION_GRANTED
                        ) {
                            notifyPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
                        }
                        viewModel.startBot()
                    },
                    onStop = { viewModel.stopBot() },
                )
                1 -> BossList(
                    viewModel = viewModel,
                    floors = ui.floors,
                    settings = ui.settings,
                    message = ui.message,
                    running = running,
                    engineRunning = engineRunning,
                    scanningBosses = scanningBosses,
                    toast = toast,
                    bossLog = bossLog,
                    floorExpanded = floorExpanded,
                    sessionKills = sessionKills,
                    onGlobals = { showGlobals = true },
                    onBoss = { editedBoss = it },
                )
                2 -> WorksTab(
                    floors = ui.works,
                    log = workLog,
                    scanning = scanningWorks,
                    onScan = { viewModel.scanWorksNow() },
                ) { work, enabled ->
                    viewModel.setWorkEnabled(work.id, enabled)
                }
                3 -> GearTab(
                    items = ui.gear,
                    weaponLog = weaponLog,
                    petLog = petLog,
                    statLog = statLog,
                    scanning = scanningGear,
                    gold = player.gold,
                    pills = player.pills,
                    weaponCurrency = ui.upgradeWeaponCurrency,
                    petCurrency = ui.upgradePetCurrency,
                    statSettings = ui.statUpgrades,
                    statProgress = ui.statProgress,
                    onStatChange = viewModel::setStatUpgrades,
                    onRefreshStatProgress = viewModel::reloadStatProgress,
                    onFetchStatProgress = viewModel::fetchStatProgressFromServer,
                    onScan = { viewModel.scanGearNow() },
                    onWeaponCurrency = { viewModel.setUpgradeCurrency("weapon", it) },
                    onPetCurrency = { viewModel.setUpgradeCurrency("pet", it) },
                ) { item, picked ->
                    viewModel.setGearPicked(item.kind, item.id, picked)
                }
                4 -> StashTab(
                    floors = ui.works,
                    stash = ui.stashSets,
                    stashLinks = ui.stashLinks,
                    scanning = scanningStash,
                    onRefresh = { viewModel.refreshStashNow(announce = true) },
                    onOpen = { viewModel.refreshStashNow(announce = false) },
                )
                5 -> MutagenTab(
                    ui.mutagensEnabled,
                    ui.mutagenTargets,
                    mutagenLog,
                    mutagenChests,
                    viewModel::setMutagens,
                    viewModel::refreshMutagenChests,
                )
                6 -> CasinoTab(
                    dice = ui.diceSettings,
                    poker = ui.pokerSettings,
                    bucks = player.bucks,
                    diceRewards = diceRewards,
                    pokerRewards = pokerRewards,
                    chipPrice = pokerChipPrice,
                    diceLog = diceLog,
                    pokerLog = pokerLog,
                    onDice = viewModel::setDiceSettings,
                    onPoker = viewModel::setPokerSettings,
                    onRefresh = viewModel::refreshCasinoCatalog,
                )
                7 -> PvpTab(ui.pvpSettings, player.combatRating, pvpEnergy, pvpLog, viewModel::setPvpSettings)
                8 -> EventTab(
                    settings = ui.eventFight,
                    snapshot = event,
                    fightLine = eventFight,
                    sessionKills = eventSessionKills,
                    log = eventLog,
                    refreshing = scanningEvent,
                    onSettings = viewModel::setEventFight,
                    onRefresh = viewModel::refreshEvent,
                )
                else -> SessionDropTab(sessionDrops)
            }
        }
    }

    editedBoss?.let { boss ->
        BossSettingsSheet(
            boss = boss,
            sessionKills = sessionKills[boss.id] ?: 0,
            onDismiss = { editedBoss = null },
            onSave = { saved ->
                viewModel.updateBoss(saved)
                editedBoss = null
            },
        )
    }

    if (showImports) {
        SetupSheet(
            setup = ui.setup,
            onDismiss = { showImports = false },
            onSaveTelegram = viewModel::saveTelegramFields,
            onSaveTelegramJson = viewModel::saveTelegramJsonText,
            onSaveToken = viewModel::saveGameTokenText,
            onSaveInitData = viewModel::saveInitDataText,
            onSaveConfigText = viewModel::importConfigText,
            onSaveDatabaseText = viewModel::importDatabaseText,
            onImportConfig = { openConfig.launch(arrayOf("application/json", "text/*", "*/*")) },
            onImportDatabase = { openDb.launch(arrayOf("application/json", "text/*", "*/*")) },
            onImportToken = { openToken.launch(arrayOf("text/*", "*/*")) },
            onImportTelegram = { openTelegram.launch(arrayOf("application/json", "text/*", "*/*")) },
            onImportWorks = { openWorks.launch(arrayOf("application/json", "text/*", "*/*")) },
        )
    }

    telegramPrompt?.let { prompt ->
        TelegramLoginDialog(
            prompt = prompt,
            onSubmit = { TelegramPromptBus.submit(it) },
            onCancel = { TelegramPromptBus.cancel() },
        )
    }

    if (showGlobals) {
        GlobalSettingsSheet(
            settings = ui.settings,
            onDismiss = { showGlobals = false },
            onSave = {
                viewModel.updateSettings(it)
                showGlobals = false
            },
        )
    }
}

private fun engineStatusLine(running: Boolean, engineRunning: Boolean, activity: String): String {
    val detail = activity.trim()
    return when {
        engineRunning && detail.isNotBlank() && detail != "Стоит" -> detail
        engineRunning -> "Работает"
        running -> "Служба включена"
        else -> "Стоит"
    }
}
