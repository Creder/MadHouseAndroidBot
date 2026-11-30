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
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BossScreen(viewModel: BossViewModel) {
    val floors by viewModel.floors.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val message by viewModel.message.collectAsStateWithLifecycle()
    val running by viewModel.running.collectAsStateWithLifecycle()
    val battle by viewModel.battle.collectAsStateWithLifecycle()
    val mainLog by viewModel.mainLog.collectAsStateWithLifecycle()
    val activityLog by viewModel.activityLog.collectAsStateWithLifecycle()
    val player by viewModel.player.collectAsStateWithLifecycle()
    val workFloors by viewModel.works.collectAsStateWithLifecycle()
    val workLog by viewModel.workLog.collectAsStateWithLifecycle()
    val scanningWorks by viewModel.scanningWorks.collectAsStateWithLifecycle()
    val stashSets by viewModel.stashSets.collectAsStateWithLifecycle()
    val stashLinks by viewModel.stashLinks.collectAsStateWithLifecycle()
    val scanningStash by viewModel.scanningStash.collectAsStateWithLifecycle()
    val scanningBosses by viewModel.scanningBosses.collectAsStateWithLifecycle()
    val gear by viewModel.gear.collectAsStateWithLifecycle()
    val gearLog by viewModel.gearLog.collectAsStateWithLifecycle()
    val scanningGear by viewModel.scanningGear.collectAsStateWithLifecycle()
    val upgradeWeaponCurrency by viewModel.upgradeWeaponCurrency.collectAsStateWithLifecycle()
    val upgradePetCurrency by viewModel.upgradePetCurrency.collectAsStateWithLifecycle()
    val mutagensOn by viewModel.mutagensEnabled.collectAsStateWithLifecycle()
    val mutagenTargets by viewModel.mutagenTargets.collectAsStateWithLifecycle()
    val mutagenLog by viewModel.mutagenLog.collectAsStateWithLifecycle()
    val diceSettings by viewModel.diceSettings.collectAsStateWithLifecycle()
    val diceLog by viewModel.diceLog.collectAsStateWithLifecycle()
    val statUpgrades by viewModel.statUpgrades.collectAsStateWithLifecycle()
    val statProgress by viewModel.statProgress.collectAsStateWithLifecycle()
    val pvpSettings by viewModel.pvpSettings.collectAsStateWithLifecycle()
    val pvpLog by viewModel.pvpLog.collectAsStateWithLifecycle()
    val sessionDrops by viewModel.sessionDrops.collectAsStateWithLifecycle()
    val engineRunning by viewModel.engineRunning.collectAsStateWithLifecycle()
    val toast by viewModel.toast.collectAsStateWithLifecycle()
    val setup by viewModel.setup.collectAsStateWithLifecycle()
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
    val pagerState = rememberPagerState(pageCount = { 9 })
    val scope = rememberCoroutineScope()
    val pages = listOf(
        "Персонаж", "Боссы", "Работенка", "Прокачка", "Заначки",
        "Катализаторы", "Кости", "PVP", "Дроп",
    )

    Scaffold(
        topBar = {
            Column {
                TopAppBar(
                    title = { Text("MadHouse") },
                    actions = {
                        TextButton(onClick = { showImports = true }) {
                            Text("Настройки")
                        }
                    },
                )
                ScrollableTabRow(selectedTabIndex = pagerState.currentPage, edgePadding = 8.dp) {
                    pages.forEachIndexed { index, title ->
                        Tab(
                            selected = pagerState.currentPage == index,
                            onClick = { scope.launch { pagerState.animateScrollToPage(index) } },
                            text = { Text(title) },
                        )
                    }
                }
            }
        },
        bottomBar = {
            if (pagerState.currentPage == 1) {
                BattleBar(
                    battle = battle,
                    expanded = showBattle,
                    onToggle = { showBattle = !showBattle },
                )
            }
        },
    ) { padding ->
        HorizontalPager(
            state = pagerState,
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
        ) { page ->
            when (page) {
                0 -> CharacterTab(player)
                1 -> BossList(
                    viewModel = viewModel,
                    floors = floors,
                    settings = settings,
                    message = message,
                    running = running,
                    engineRunning = engineRunning,
                    scanningBosses = scanningBosses,
                    toast = toast,
                    activityLog = activityLog,
                    mainLog = mainLog,
                    floorExpanded = floorExpanded,
                    onGlobals = { showGlobals = true },
                    onBoss = { editedBoss = it },
                    onStart = {
                        if (Build.VERSION.SDK_INT >= 33 &&
                            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS)
                            != android.content.pm.PackageManager.PERMISSION_GRANTED
                        ) {
                            notifyPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
                        }
                        viewModel.startBot()
                    },
                )
                2 -> WorksTab(
                    floors = workFloors,
                    log = workLog,
                    scanning = scanningWorks,
                    onScan = { viewModel.scanWorksNow() },
                ) { work, enabled ->
                    viewModel.setWorkEnabled(work.id, enabled)
                }
                3 -> GearTab(
                    items = gear,
                    log = gearLog,
                    scanning = scanningGear,
                    gold = player.gold,
                    pills = player.pills,
                    weaponCurrency = upgradeWeaponCurrency,
                    petCurrency = upgradePetCurrency,
                    statSettings = statUpgrades,
                    statProgress = statProgress,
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
                    floors = workFloors,
                    stash = stashSets,
                    stashLinks = stashLinks,
                    scanning = scanningStash,
                    onRefresh = { viewModel.refreshStashNow(announce = true) },
                    onOpen = { viewModel.refreshStashNow(announce = false) },
                )
                5 -> MutagenTab(mutagensOn, mutagenTargets, mutagenLog, viewModel::setMutagens)
                6 -> DiceTab(diceSettings, diceLog, viewModel::setDiceSettings)
                7 -> PvpTab(pvpSettings, player.combatRating, pvpLog, viewModel::setPvpSettings)
                8 -> SessionDropTab(sessionDrops)
            }
        }
    }

    editedBoss?.let { boss ->
        BossSettingsSheet(
            boss = boss,
            onDismiss = { editedBoss = null },
            onSave = { saved ->
                viewModel.updateBoss(saved)
                editedBoss = null
            },
        )
    }

    if (showImports) {
        SetupSheet(
            setup = setup,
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
            settings = settings,
            onDismiss = { showGlobals = false },
            onSave = {
                viewModel.updateSettings(it)
                showGlobals = false
            },
        )
    }
}

@Composable
private fun BossList(
    viewModel: BossViewModel,
    floors: List<madhouse.bot.data.FloorGroup>,
    settings: GlobalSettings,
    message: String?,
    running: Boolean,
    engineRunning: Boolean,
    scanningBosses: Boolean,
    toast: String?,
    activityLog: List<String>,
    mainLog: List<String>,
    floorExpanded: androidx.compose.runtime.snapshots.SnapshotStateMap<Int, Boolean>,
    onGlobals: () -> Unit,
    onBoss: (BossRow) -> Unit,
    onStart: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 12.dp),
    ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Button(
                    onClick = onStart,
                    enabled = !running,
                    modifier = Modifier.weight(1f),
                ) {
                    Text("Старт")
                }
                OutlinedButton(
                    onClick = { viewModel.stopBot() },
                    enabled = running,
                    modifier = Modifier.weight(1f),
                ) {
                    Text("Стоп")
                }
            }
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedButton(onClick = onGlobals, modifier = Modifier.weight(1f)) {
                    Text("Общее")
                }
                OutlinedButton(
                    onClick = { viewModel.scanBossesNow() },
                    enabled = !scanningBosses && !engineRunning,
                    modifier = Modifier.weight(1f),
                ) {
                    Text(if (scanningBosses) "Сканирую…" else "Скан боссов")
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Checkbox(
                    checked = settings.befriend,
                    onCheckedChange = { viewModel.setBefriend(it) },
                )
                Text("Заявка в друзья после боя")
            }
            Text(
                buildString {
                    append("Служба: ")
                    append(if (running) "вкл" else "выкл")
                    append(" · Движок: ")
                    append(if (engineRunning) "бьёт/ждёт" else "стоит")
                    append(" · В очереди: ")
                    append(viewModel.queueCount)
                    if (viewModel.queueCount > 0) {
                        append(" · уник. дроп осталось: ")
                        append(viewModel.queueUniqueRemaining)
                    }
                },
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(vertical = 6.dp),
            )
            ChannelJournal(
                title = "Журнал",
                lines = activityLog.ifEmpty { mainLog },
                startOpen = true,
            )
            if (!message.isNullOrBlank()) {
                Text(
                    message.orEmpty(),
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(vertical = 8.dp),
                )
            }
            toast?.takeIf { it.isNotBlank() }?.let { line ->
                Text(line, modifier = Modifier.padding(bottom = 8.dp))
                LaunchedEffect(line) {
                    viewModel.clearToast()
                }
            }
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = 12.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                floors.forEach { floor ->
                    val floorOpen = floorExpanded[floor.floorNumber] ?: false
                    val queuedBosses = floor.blocks.flatMap { it.bosses }.filter { it.enabled }
                    val queued = queuedBosses.size
                    val queuedDrops = queuedBosses.sumOf { it.remaining.size }
                    item(key = "floor-${floor.floorNumber}-${floor.title}") {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { floorExpanded[floor.floorNumber] = !floorOpen }
                                .padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(floor.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                            Spacer(Modifier.weight(1f))
                            if (queued > 0) {
                                Text(
                                    buildString {
                                        append("в очереди $queued")
                                        append(" · уник. $queuedDrops")
                                    },
                                    color = MaterialTheme.colorScheme.primary,
                                    style = MaterialTheme.typography.bodySmall,
                                    modifier = Modifier.padding(end = 8.dp),
                                )
                            }
                            Icon(
                                if (floorOpen) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                                contentDescription = null,
                            )
                        }
                    }
                    if (floorOpen) {
                        floor.blocks.forEach { block ->
                            item(key = "block-${floor.floorNumber}-${block.title}") {
                                Text(
                                    block.title,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.padding(start = 4.dp, top = 6.dp, bottom = 2.dp),
                                )
                            }
                            items(block.bosses, key = { it.id }) { boss ->
                                BossCard(boss = boss, onClick = { onBoss(boss) })
                            }
                        }
                    }
                }
            }
        }
    }

@Composable
private fun BossCard(boss: BossRow, onClick: () -> Unit) {
    var lootOpen by remember(boss.id) { mutableStateOf(false) }
    val reward = rewardText(boss)
    val dropsDone = boss.allUniqueDropsCollected()
    val dropLine = boss.uniqueDropCountLine()
    val dropTextColor = when {
        dropsDone -> Color(0xFF2E7D32)
        boss.remaining.isNotEmpty() -> MaterialTheme.colorScheme.onSurface
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 6.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (dropsDone) {
                Color(0xFFE8F5E9)
            } else {
                MaterialTheme.colorScheme.surfaceContainerLow
            },
        ),
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Column(modifier = Modifier.fillMaxWidth().clickable(onClick = onClick)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        boss.name,
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.weight(1f),
                        color = if (dropsDone) Color(0xFF1B5E20) else MaterialTheme.colorScheme.onSurface,
                    )
                    if (boss.enabled) {
                        Text("в очереди", color = MaterialTheme.colorScheme.primary)
                    }
                }
                Text(killsLine(boss.killCount))
                Text(
                    dropLine,
                    style = MaterialTheme.typography.bodySmall,
                    color = dropTextColor,
                    fontWeight = if (dropsDone) FontWeight.SemiBold else FontWeight.Normal,
                )
                if (reward != null) {
                    Text(
                        reward,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (rewardCapped(boss)) {
                            MaterialTheme.colorScheme.outline
                        } else {
                            MaterialTheme.colorScheme.onSurface
                        },
                    )
                }
                if (boss.enabled) {
                    HorizontalDivider(modifier = Modifier.padding(vertical = 6.dp))
                    Text(
                        "${labelOf(approachLabels, boss.approach)} · ${labelOf(inviteLabels, boss.invite)}",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Text(labelOf(stopLabels, boss.stop), style = MaterialTheme.typography.bodySmall)
                } else {
                    Text("Не в очереди — включи в настройках", style = MaterialTheme.typography.bodySmall)
                }
            }
            TextButton(
                onClick = { lootOpen = true },
                contentPadding = PaddingValues(0.dp),
            ) {
                Text("Лут")
            }
        }
    }
    if (lootOpen) {
        BossLootDialog(boss = boss, onDismiss = { lootOpen = false })
    }
}

@Composable
private fun BossLootDialog(boss: BossRow, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Закрыть") }
        },
        title = { Text(boss.name) },
        text = {
            Column(
                modifier = Modifier
                    .heightIn(max = 420.dp)
                    .verticalScroll(rememberScrollState()),
            ) {
                val catalysts = boss.catalystLines()
                if (catalysts.isNotEmpty()) {
                    Text("Катализаторы", fontWeight = FontWeight.SemiBold)
                    catalysts.forEach { name ->
                        Text(name, style = MaterialTheme.typography.bodySmall)
                    }
                    Spacer(Modifier.height(8.dp))
                }
                if (boss.remaining.isNotEmpty() || boss.unlocked.isNotEmpty()) {
                    Text(
                        "Уникальный дроп · осталось ${boss.remaining.size} из ${boss.remaining.size + boss.unlocked.size}",
                        fontWeight = FontWeight.SemiBold,
                    )
                    boss.remaining.forEach { item ->
                        Text(
                            dropLabel(item, boss.remaining),
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                    boss.unlocked.forEach { item ->
                        Text(
                            dropLabel(item, boss.unlocked),
                            color = Color(0xFF2E7D32),
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
                if (catalysts.isEmpty() && boss.remaining.isEmpty() && boss.unlocked.isEmpty()) {
                    Text("Нет данных. Нажми «Скан боссов».")
                }
            }
        },
    )
}

private fun rewardText(boss: BossRow): String? {
    val parts = mutableListOf<String>()
    boss.rewardExp?.let { parts.add("${groupDigits(it)} опыта") }
    boss.rewardGold?.let { parts.add("${groupDigits(it)} монет") }
    boss.rewardPills?.let { parts.add("${groupDigits(it)} пилюль") }
    return parts.takeIf { it.isNotEmpty() }?.joinToString(" · ")
}

private fun rewardCapped(boss: BossRow): Boolean {
    if (boss.rewardEligible == false) return true
    val level = boss.playerLevel ?: return false
    val cap = boss.rewardUntilLevel ?: return false
    return level >= cap
}

private fun groupDigits(value: Int): String =
    value.toString().reversed().chunked(3).joinToString(" ").reversed()

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BossSettingsSheet(
    boss: BossRow,
    onDismiss: () -> Unit,
    onSave: (BossRow) -> Unit,
) {
  var enabled by remember(boss.id) { mutableStateOf(boss.enabled) }
    var approach by remember(boss.id) { mutableStateOf(boss.approach) }
    var invite by remember(boss.id) { mutableStateOf(boss.invite) }
    var stop by remember(boss.id) { mutableStateOf(boss.stop) }
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(
            modifier = Modifier
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 12.dp),
        ) {
            Text(boss.name, style = MaterialTheme.typography.titleLarge)
            Text(killsLine(boss.killCount))
            Spacer(Modifier.height(12.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(checked = enabled, onCheckedChange = { enabled = it })
                Text("В очереди")
            }
            ChoiceRow("Ходить", approachLabels, approach) { approach = it }
            ChoiceRow("Приглашать", inviteLabels, invite) { invite = it }
            ChoiceRow("Остановка", stopLabels, stop) { stop = it }
            Button(
                onClick = {
                    onSave(boss.copy(enabled = enabled, approach = approach, invite = invite, stop = stop))
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 16.dp),
            ) {
                Text("Сохранить")
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun GlobalSettingsSheet(
    settings: GlobalSettings,
    onDismiss: () -> Unit,
    onSave: (GlobalSettings) -> Unit,
) {
    var inviteWait by remember { mutableStateOf(settings.inviteWaitSeconds.toString()) }
    var acceptFrom by remember { mutableStateOf(settings.acceptFrom.joinToString(", ")) }
    var acceptInvite by remember { mutableStateOf(settings.acceptFromInvite) }
    var useMedkits by remember { mutableStateOf(settings.useMedkits) }
    var preventDeath by remember { mutableStateOf(settings.preventDeath) }
    var buyMedkits by remember { mutableStateOf(settings.buyMedkits) }
    var buyQty by remember { mutableStateOf(settings.buyQuantity.toString()) }
    var medkitType by remember { mutableStateOf(settings.medkitType) }
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(modifier = Modifier.padding(20.dp)) {
            Text("Ожидание приглашения, сек", fontWeight = FontWeight.SemiBold)
            TextFieldLike(inviteWait) { inviteWait = it }
            Text("Принимать приглашения от (через запятую)")
            TextFieldLike(acceptFrom) { acceptFrom = it }
            ToggleRow("Приглашать всех друзей в бою", acceptInvite) { acceptInvite = it }
            ToggleRow("Пить аптечку", useMedkits) { useMedkits = it }
            ToggleRow("От смерти", preventDeath) { preventDeath = it }
            ToggleRow("Докупать аптечки", buyMedkits) { buyMedkits = it }
            Text("Докупать, шт")
            TextFieldLike(buyQty) { buyQty = it }
            ChoiceRow(
                "Тип",
                listOf("heal_10" to "10%", "heal_full" to "100%"),
                medkitType,
            ) { medkitType = it }
            Button(
                onClick = {
                    onSave(
                        GlobalSettings(
                            inviteWaitSeconds = inviteWait.toDoubleOrNull() ?: settings.inviteWaitSeconds,
                            acceptFrom = parseUsernames(acceptFrom),
                            acceptFromInvite = acceptInvite,
                            useMedkits = useMedkits,
                            preventDeath = preventDeath,
                            buyMedkits = buyMedkits,
                            buyQuantity = buyQty.toIntOrNull() ?: settings.buyQuantity,
                            medkitType = medkitType,
                            befriend = settings.befriend,
                        ),
                    )
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 16.dp),
            ) {
                Text("Сохранить")
            }
        }
    }
}

@Composable
private fun ChoiceRow(
    title: String,
    choices: List<Pair<String, String>>,
    selected: String,
    onPick: (String) -> Unit,
) {
    Column(modifier = Modifier.padding(vertical = 6.dp)) {
        Text(title, fontWeight = FontWeight.SemiBold)
        choices.forEach { (code, label) ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onPick(code) }
                    .padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(if (code == selected) "● $label" else "○ $label")
            }
        }
    }
}

@Composable
private fun ToggleRow(title: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
private fun TextFieldLike(value: String, onChange: (String) -> Unit) {
    androidx.compose.material3.OutlinedTextField(
        value = value,
        onValueChange = onChange,
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SetupSheet(
    setup: SetupSnapshot,
    onDismiss: () -> Unit,
    onSaveTelegram: (TelegramFields) -> Unit,
    onSaveTelegramJson: (String) -> Unit,
    onSaveToken: (String) -> Unit,
    onSaveInitData: (String) -> Unit,
    onSaveConfigText: (String) -> Unit,
    onSaveDatabaseText: (String) -> Unit,
    onImportConfig: () -> Unit,
    onImportDatabase: () -> Unit,
    onImportToken: () -> Unit,
    onImportTelegram: () -> Unit,
    onImportWorks: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var apiId by remember(setup) { mutableStateOf(setup.telegram.apiId) }
    var apiHash by remember(setup) { mutableStateOf(setup.telegram.apiHash) }
    var phone by remember(setup) { mutableStateOf(setup.telegram.phone) }
    var bot by remember(setup) { mutableStateOf(setup.telegram.bot) }
    var telegramJsonPaste by remember { mutableStateOf("") }
    var tokenPaste by remember { mutableStateOf("") }
    var initDataPaste by remember { mutableStateOf("") }
    var configPaste by remember { mutableStateOf("") }
    var databasePaste by remember { mutableStateOf("") }
    var showHash by remember { mutableStateOf(false) }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text("Настройки и данные", style = MaterialTheme.typography.titleLarge)
            SetupStatusLine("Вход в игру", setup.canAuthenticate)
            SetupStatusLine("Telegram (TDLib)", setup.telegramReady)
            SetupStatusLine("Ключ token.txt", setup.hasToken)
            SetupStatusLine("База боссов (${setup.bossCount})", setup.hasDatabase)

            Text("Telegram для автоключа", fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 8.dp))
            Text(
                "api_id и api_hash с my.telegram.org. Телефон — для первого входа (код в приложении Telegram).",
                style = MaterialTheme.typography.bodySmall,
            )
            Text("api_id", style = MaterialTheme.typography.bodySmall)
            TextFieldLike(apiId) { apiId = it }
            Text("api_hash", style = MaterialTheme.typography.bodySmall)
            androidx.compose.material3.OutlinedTextField(
                value = apiHash,
                onValueChange = { apiHash = it },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                visualTransformation = if (showHash) {
                    androidx.compose.ui.text.input.VisualTransformation.None
                } else {
                    androidx.compose.ui.text.input.PasswordVisualTransformation()
                },
                trailingIcon = {
                    TextButton(onClick = { showHash = !showHash }) {
                        Text(if (showHash) "Скрыть" else "Показать")
                    }
                },
            )
            Text("телефон +7…", style = MaterialTheme.typography.bodySmall)
            TextFieldLike(phone) { phone = it }
            Text("бот игры (без @)", style = MaterialTheme.typography.bodySmall)
            TextFieldLike(bot) { bot = it }
            Button(
                onClick = { onSaveTelegram(TelegramFields(apiId, apiHash, phone, bot)) },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("Сохранить Telegram")
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedButton(onClick = onImportTelegram, modifier = Modifier.weight(1f)) {
                    Text("Импорт telegram.json")
                }
            }
            Text("Или вставь JSON", style = MaterialTheme.typography.bodySmall)
            MultilineField(telegramJsonPaste, minLines = 3) { telegramJsonPaste = it }
            OutlinedButton(
                onClick = { onSaveTelegramJson(telegramJsonPaste) },
                modifier = Modifier.fillMaxWidth(),
                enabled = telegramJsonPaste.isNotBlank(),
            ) {
                Text("Сохранить JSON Telegram")
            }

            HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
            Text("Ключ игры (JWT)", fontWeight = FontWeight.SemiBold)
            Text(
                "Можно вставить готовый ключ вместо автовхода через Telegram.",
                style = MaterialTheme.typography.bodySmall,
            )
            MultilineField(tokenPaste, minLines = 2) { tokenPaste = it }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                Button(
                    onClick = { onSaveToken(tokenPaste) },
                    modifier = Modifier.weight(1f),
                    enabled = tokenPaste.isNotBlank(),
                ) {
                    Text("Сохранить ключ")
                }
                OutlinedButton(onClick = onImportToken, modifier = Modifier.weight(1f)) {
                    Text("Из файла")
                }
            }

            Text("initData (опционально)", fontWeight = FontWeight.SemiBold)
            Text(
                "Одна строка initData с hash= — обмен на ключ без TDLib.",
                style = MaterialTheme.typography.bodySmall,
            )
            MultilineField(initDataPaste, minLines = 2) { initDataPaste = it }
            OutlinedButton(
                onClick = { onSaveInitData(initDataPaste) },
                modifier = Modifier.fillMaxWidth(),
                enabled = initDataPaste.isNotBlank(),
            ) {
                Text("Сохранить initData")
            }

            HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
            Text("Файлы бота", fontWeight = FontWeight.SemiBold)
            Text(
                "Можно вставить JSON или выбрать файл. Пустой конфиг создаётся сам; боссы — по базе или скану.",
                style = MaterialTheme.typography.bodySmall,
            )
            Text("boss_clicker.json", fontWeight = FontWeight.SemiBold)
            MultilineField(configPaste, minLines = 2) { configPaste = it }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                Button(
                    onClick = { onSaveConfigText(configPaste) },
                    modifier = Modifier.weight(1f),
                    enabled = configPaste.isNotBlank(),
                ) {
                    Text("Сохранить")
                }
                OutlinedButton(onClick = onImportConfig, modifier = Modifier.weight(1f)) {
                    Text("Файл")
                }
            }
            Text("boss_drops.json", fontWeight = FontWeight.SemiBold)
            MultilineField(databasePaste, minLines = 2) { databasePaste = it }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                Button(
                    onClick = { onSaveDatabaseText(databasePaste) },
                    modifier = Modifier.weight(1f),
                    enabled = databasePaste.isNotBlank(),
                ) {
                    Text("Сохранить")
                }
                OutlinedButton(onClick = onImportDatabase, modifier = Modifier.weight(1f)) {
                    Text("Файл")
                }
            }
            OutlinedButton(onClick = onImportWorks, modifier = Modifier.fillMaxWidth()) {
                Text("Импорт works.json")
            }
            Spacer(Modifier.height(12.dp))
        }
    }
}

@Composable
private fun SetupStatusLine(title: String, ok: Boolean) {
    Text(
        (if (ok) "✓" else "○") + " $title",
        color = if (ok) Color(0xFF2E7D32) else MaterialTheme.colorScheme.onSurfaceVariant,
        style = MaterialTheme.typography.bodyMedium,
    )
}

@Composable
private fun MultilineField(value: String, minLines: Int, onChange: (String) -> Unit) {
    androidx.compose.material3.OutlinedTextField(
        value = value,
        onValueChange = onChange,
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        minLines = minLines,
    )
}

@Composable
private fun TelegramLoginDialog(
    prompt: madhouse.bot.auth.TelegramPrompt,
    onSubmit: (String) -> Unit,
    onCancel: () -> Unit,
) {
    var value by remember(prompt) { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text(prompt.title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(prompt.hint)
                androidx.compose.material3.OutlinedTextField(
                    value = value,
                    onValueChange = { value = it },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = !prompt.secret,
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onSubmit(value) }) { Text("OK") }
        },
        dismissButton = {
            TextButton(onClick = onCancel) { Text("Отмена") }
        },
    )
}

@Composable
private fun BattleBar(
    battle: BattleSnapshot,
    expanded: Boolean,
    onToggle: () -> Unit,
) {
    val active = battle.active
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = if (active) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
        tonalElevation = 6.dp,
    ) {
        Column(modifier = Modifier.navigationBarsPadding()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onToggle)
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    if (active) "Сейчас в бою" else "Бой",
                    style = MaterialTheme.typography.labelMedium,
                    color = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    if (active) battle.bossName.orEmpty() else "Сейчас нет активного боя",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = if (active) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Icon(if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore, null)
        }
        AnimatedVisibility(expanded) {
            Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                if (battle.bossHealth != null && battle.bossMaxHealth != null) {
                    Text("Здоровье босса: ${battle.bossHealth} / ${battle.bossMaxHealth}")
                }
                if (!battle.elapsedLabel.isNullOrBlank()) {
                    Text("В бою: ${battle.elapsedLabel}")
                }
                Text("Игроки:")
                if (battle.participants.isEmpty()) {
                    Text("  —")
                } else {
                    battle.participants.forEach { person ->
                        val hp = if (person.health != null && person.maxHealth != null) {
                            ", HP ${person.health}/${person.maxHealth}"
                        } else {
                            ""
                        }
                        val dmg = person.damageDealt?.let { ", урон $it" }.orEmpty()
                        val leader = if (person.leader) ", лидер" else ""
                        Text("  · ${person.name}$hp$dmg$leader")
                    }
                }
            }
        }
        HorizontalDivider()
        }
    }
}
