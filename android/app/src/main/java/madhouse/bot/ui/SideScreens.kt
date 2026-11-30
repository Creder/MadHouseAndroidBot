package madhouse.bot.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import madhouse.bot.data.DiceSettings
import madhouse.bot.data.PvpSettings
import madhouse.bot.data.StatUpgradeProgress
import madhouse.bot.data.StatUpgradeSettings
import madhouse.bot.data.statProgressLabel
import madhouse.bot.data.defaultDiceCombos
import kotlinx.coroutines.launch
import madhouse.bot.data.BossStashLink
import madhouse.bot.data.GearItem
import madhouse.bot.data.upgradeCurrencyChoices
import madhouse.bot.data.upgradeCurrencyShort
import madhouse.bot.data.StashSet
import madhouse.bot.data.WorkFloor
import madhouse.bot.data.WorkRow
import madhouse.bot.data.groupStash
import madhouse.bot.data.mutagenTypes
import madhouse.bot.data.stashSource
import madhouse.bot.data.stashSummary
import madhouse.bot.engine.game.PlayerCard

@Composable
fun ChannelJournal(title: String, lines: List<String>, startOpen: Boolean = false) {
    var open by remember { mutableStateOf(startOpen) }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { open = !open }
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("$title (${lines.size})", fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.weight(1f))
        Icon(if (open) Icons.Default.ExpandLess else Icons.Default.ExpandMore, contentDescription = null)
    }
    AnimatedVisibility(open) {
        Card(modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
            Column(
                modifier = Modifier
                    .heightIn(max = 160.dp)
                    .verticalScroll(rememberScrollState())
                    .padding(10.dp),
            ) {
                if (lines.isEmpty()) {
                    Text("Пока пусто", style = MaterialTheme.typography.bodySmall)
                } else {
                    Text(lines.joinToString("\n"), style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

@Composable
fun CharacterTab(
    card: PlayerCard,
    mainLog: List<String>,
    running: Boolean,
    engineRunning: Boolean,
    onStart: () -> Unit,
    onStop: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .navigationBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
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
                onClick = onStop,
                enabled = running,
                modifier = Modifier.weight(1f),
            ) {
                Text("Стоп")
            }
        }
        Text(
            buildString {
                append("Служба: ")
                append(if (running) "вкл" else "выкл")
                append(" · Движок: ")
                append(if (engineRunning) "бьёт/ждёт" else "стоит")
            },
            style = MaterialTheme.typography.bodySmall,
        )
        if (card.nickname.isNotBlank()) {
            Text(card.nickname, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        }
        ProfileLine("Уровень", fmtCount(card.level))
        ProfileLine(
            "Опыт",
            if (card.currentExp != null && card.expToNext != null) {
                "${fmtCount(card.currentExp)} / ${fmtCount(card.expToNext)}"
            } else {
                "—"
            },
        )
        ProfileLine(
            "Энергия",
            if (card.energy != null || card.energyMax != null) {
                "${fmtCount(card.energy)} / ${fmtCount(card.energyMax)}"
            } else {
                "—"
            },
        )
        ProfileLine("Монеты", fmtCount(card.gold))
        ProfileLine("Пилюли", fmtCount(card.pills))
        ProfileLine("Баксы", fmtCount(card.bucks))
        Text("Характеристики", fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 8.dp))
        if (card.stats.isEmpty()) {
            ProfileLine("Характеристики", "—")
        } else {
            card.stats.forEach { (title, value) ->
                ProfileLine(title, fmtCount(value))
            }
        }
        if (!card.message.isNullOrBlank()) {
            Text(card.message, color = MaterialTheme.colorScheme.error)
        }
        ChannelJournal(
            title = "Общий журнал",
            lines = mainLog,
            startOpen = true,
        )
    }
}

@Composable
private fun ProfileLine(title: String, value: String) {
    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(title, modifier = Modifier.weight(1f))
        Text(value, fontWeight = FontWeight.SemiBold)
    }
}

private fun fmtCount(value: Long?): String {
    if (value == null) return "—"
    val negative = value < 0
    val digits = kotlin.math.abs(value).toString()
    val grouped = digits.reversed().chunked(3).joinToString(" ").reversed()
    return if (negative) "-$grouped" else grouped
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WorksTab(
    floors: List<WorkFloor>,
    log: List<String>,
    scanning: Boolean,
    onScan: () -> Unit,
    onToggle: (WorkRow, Boolean) -> Unit,
) {
    WorkLocations(floors, log, scanning, onScan, onToggle)
}

@Composable
fun StashTab(
    floors: List<WorkFloor>,
    stash: List<StashSet>,
    stashLinks: List<BossStashLink>,
    scanning: Boolean,
    onRefresh: () -> Unit,
    onOpen: () -> Unit,
) {
    StashPage(floors, stash, stashLinks, scanning, onRefresh, onOpen)
}

@Composable
private fun WorkLocations(
    floors: List<WorkFloor>,
    log: List<String>,
    scanning: Boolean,
    onScan: () -> Unit,
    onToggle: (WorkRow, Boolean) -> Unit,
) {
    val floorExpanded = remember { mutableStateMapOf<Int, Boolean>() }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .navigationBarsPadding()
            .padding(horizontal = 12.dp),
    ) {
        Text(
            "Отмеченные локации идут после каждого боя, сверху вниз. Если ничего не отмечено — работенка не выполняется.",
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.padding(vertical = 8.dp),
        )
        Button(onClick = onScan, enabled = !scanning, modifier = Modifier.fillMaxWidth()) {
            Text(if (scanning) "Сканирую…" else "Сканировать работенку")
        }
        Spacer(Modifier.height(8.dp))
        ChannelJournal("Журнал", log)
        if (floors.isEmpty()) {
            Text(
                "Скан запишет открытые локации в файл приложения.",
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(bottom = 8.dp),
            )
        }
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = 12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            floors.forEach { floor ->
                val floorOpen = floorExpanded[floor.floorNumber] ?: false
                val enabled = floor.blocks.sumOf { block -> block.works.count { it.enabled } }
                item(key = "work-floor-${floor.floorNumber}-${floor.title}") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { floorExpanded[floor.floorNumber] = !floorOpen }
                            .padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(floor.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.weight(1f))
                        if (enabled > 0) {
                            Text(
                                "включено $enabled",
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
                        item(key = "work-block-${floor.floorNumber}-${block.title}") {
                            Text(
                                block.title,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(start = 4.dp, top = 6.dp, bottom = 2.dp),
                            )
                        }
                        items(block.works, key = { it.id }) { work ->
                            WorkCard(work = work, onToggle = { onToggle(work, it) })
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun WorkCard(work: WorkRow, onToggle: (Boolean) -> Unit) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 6.dp),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Checkbox(checked = work.enabled, onCheckedChange = onToggle)
            Column(modifier = Modifier.weight(1f)) {
                Text(work.title, style = MaterialTheme.typography.titleMedium)
                val place = listOf(work.blockCode, work.blockName).filter { it.isNotBlank() }.joinToString(" · ")
                if (place.isNotBlank()) {
                    Text(place, style = MaterialTheme.typography.bodySmall)
                }
            }
            Text("${work.cycles}", fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
private fun StashPage(
    floors: List<WorkFloor>,
    stash: List<StashSet>,
    links: List<BossStashLink>,
    scanning: Boolean,
    onRefresh: () -> Unit,
    onOpen: () -> Unit,
) {
    val works = floors.flatMap { floor -> floor.blocks.flatMap { it.works } }
    val groups = groupStash(stash)
    val expanded = remember { mutableStateMapOf<String, Boolean>() }
    LaunchedEffect(Unit) {
        if (!scanning) onOpen()
    }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .navigationBarsPadding()
            .padding(horizontal = 12.dp),
    ) {
        Text(
            "Синим — элемент разблокирован, красным — ещё нет. Число — сколько деталей есть сейчас.",
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.padding(vertical = 8.dp),
        )
        Button(onClick = onRefresh, enabled = !scanning, modifier = Modifier.fillMaxWidth()) {
            Text(if (scanning) "Читаю…" else "Обновить заначки")
        }
        Spacer(Modifier.height(8.dp))
        if (stash.isEmpty()) {
            Text(
                "Список появится после обновления. Локация подтянется со скана работенки, босс — со скана боссов.",
                style = MaterialTheme.typography.bodySmall,
            )
        }
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = 12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            groups.forEach { group ->
                val hasProgress = group.sets.any { set ->
                    set.crafted > 0 || set.pieces.any { it.owned > 0 }
                }
                val groupOpen = expanded[group.title] ?: hasProgress
                item(key = "stash-group-${group.title}") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { expanded[group.title] = !groupOpen }
                            .padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(group.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.weight(1f))
                        Icon(
                            if (groupOpen) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                            contentDescription = null,
                        )
                    }
                }
                if (groupOpen) {
                    items(group.sets, key = { it.id }) { set ->
                        StashCard(set, works, links)
                    }
                }
            }
        }
    }
}

@Composable
private fun StashCard(set: StashSet, works: List<WorkRow>, links: List<BossStashLink>) {
    Card(modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp)) {
        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
            Text(set.title, style = MaterialTheme.typography.titleMedium)
            Text(stashSource(set, works, links), style = MaterialTheme.typography.bodySmall)
            Text(stashSummary(set), fontWeight = FontWeight.SemiBold)
            StashPiecesText(set, links)
        }
    }
}

@Composable
private fun StashPiecesText(set: StashSet, links: List<BossStashLink>) {
    if (set.pieces.isEmpty()) return
    val bosses = links.filter { it.setId == set.id }.groupBy { it.ingredientId }
    val unlockedColor = Color(0xFF1565C0)
    val lockedColor = Color(0xFFC62828)
    val body = buildAnnotatedString {
        set.pieces.forEachIndexed { index, piece ->
            if (index > 0) append(" · ")
            val names = bosses[piece.id].orEmpty().map { it.bossName }.filter { it.isNotBlank() }.distinct()
            val mark = if (names.isEmpty()) "" else " (${names.joinToString(", ")})"
            val title = shortStashPieceName(piece.title)
            val label = if (title.isBlank()) "${piece.owned}$mark" else "$title ${piece.owned}$mark"
            withStyle(SpanStyle(color = if (piece.purchaseUnlocked) unlockedColor else lockedColor)) {
                append(label)
            }
        }
    }
    Text(body, style = MaterialTheme.typography.bodySmall)
}

private fun shortStashPieceName(title: String): String =
    title.removePrefix("Набор ").trim().removeSurrounding("«", "»").trim()

@Composable
fun GearTab(
    items: List<GearItem>,
    log: List<String>,
    scanning: Boolean,
    gold: Long?,
    pills: Long?,
    weaponCurrency: String,
    petCurrency: String,
    statSettings: StatUpgradeSettings,
    statProgress: StatUpgradeProgress,
    onStatChange: (StatUpgradeSettings) -> Unit,
    onRefreshStatProgress: () -> Unit,
    onFetchStatProgress: () -> Unit,
    onScan: () -> Unit,
    onWeaponCurrency: (String) -> Unit,
    onPetCurrency: (String) -> Unit,
    onToggle: (GearItem, Boolean) -> Unit,
) {
    val subPager = rememberPagerState(pageCount = { 4 })
    val scope = rememberCoroutineScope()
    val gearPages = listOf("Оружие", "Питомцы", "Статы", "Журнал")
    val upgradable = items.filter { it.level < it.maxLevel }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .navigationBarsPadding(),
    ) {
        TabRow(selectedTabIndex = subPager.currentPage) {
            gearPages.forEachIndexed { index, title ->
                Tab(
                    selected = subPager.currentPage == index,
                    onClick = { scope.launch { subPager.animateScrollToPage(index) } },
                    text = { Text(title) },
                )
            }
        }
        HorizontalPager(state = subPager, modifier = Modifier.fillMaxSize()) { page ->
            when (page) {
                0 -> GearListPage(
                    title = "Оружие",
                    kind = "weapon",
                    items = items,
                    upgradable = upgradable,
                    currency = weaponCurrency,
                    gold = gold,
                    pills = pills,
                    scanning = scanning,
                    onScan = onScan,
                    onCurrency = onWeaponCurrency,
                    onToggle = onToggle,
                )
                1 -> GearListPage(
                    title = "Питомцы",
                    kind = "pet",
                    items = items,
                    upgradable = upgradable,
                    currency = petCurrency,
                    gold = gold,
                    pills = pills,
                    scanning = scanning,
                    onScan = onScan,
                    onCurrency = onPetCurrency,
                    onToggle = onToggle,
                )
                2 -> StatsUpgradePage(
                    statSettings = statSettings,
                    statProgress = statProgress,
                    onStatChange = onStatChange,
                    onRefresh = onRefreshStatProgress,
                    onFetch = onFetchStatProgress,
                )
                else -> Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 12.dp),
                ) {
                    ChannelJournal("Журнал прокачки", log, startOpen = true)
                }
            }
        }
    }
}

@Composable
private fun GearListPage(
    title: String,
    kind: String,
    items: List<GearItem>,
    upgradable: List<GearItem>,
    currency: String,
    gold: Long?,
    pills: Long?,
    scanning: Boolean,
    onScan: () -> Unit,
    onCurrency: (String) -> Unit,
    onToggle: (GearItem, Boolean) -> Unit,
) {
    fun statsLine(): String {
        val rows = items.filter { it.kind == kind }
        val picked = rows.count { it.picked }
        val done = rows.count { it.level >= it.maxLevel }
        val left = rows.count { it.picked && it.level < it.maxLevel }
        return "макс $done · в очереди $left · отмечено $picked / ${rows.size}"
    }
    val rows = upgradable.filter { it.kind == kind }
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = 12.dp),
    ) {
        item("${kind}-head") {
            Column(modifier = Modifier.padding(vertical = 8.dp)) {
                Text(
                    "До 50 уровня или пока хватает валюты. На максимуме выбрать нельзя.",
                    style = MaterialTheme.typography.bodySmall,
                )
                Text("Монеты: ${fmtCount(gold)}", fontWeight = FontWeight.SemiBold)
                Text("Пилюли: ${fmtCount(pills)}", fontWeight = FontWeight.SemiBold)
                val currencyTitle = if (kind == "weapon") "Валюта для оружия" else "Валюта для питомцев"
                UpgradeCurrencyPicker(currencyTitle, currency, onCurrency)
                Button(onClick = onScan, enabled = !scanning, modifier = Modifier.fillMaxWidth()) {
                    Text(if (scanning) "Сканирую…" else "Сканировать $title")
                }
                Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 8.dp))
                Text(statsLine(), style = MaterialTheme.typography.bodySmall)
            }
        }
        if (rows.isEmpty()) {
            item("${kind}-empty") {
                Text("Нет доступных для прокачки.", style = MaterialTheme.typography.bodySmall)
            }
        } else {
            items(rows, key = { "$kind-${it.id}" }) { item ->
                GearCard(item, currency) { checked -> onToggle(item, checked) }
            }
        }
    }
}

@Composable
private fun StatsUpgradePage(
    statSettings: StatUpgradeSettings,
    statProgress: StatUpgradeProgress,
    onStatChange: (StatUpgradeSettings) -> Unit,
    onRefresh: () -> Unit,
    onFetch: () -> Unit,
) {
    LaunchedEffect(Unit) { onRefresh() }
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = 12.dp),
    ) {
        item("stats-intro") {
            Text(
                "Раз в сутки. Счётчик «прокачано / лимит» обновляется после боя и по кнопке ниже.",
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(vertical = 8.dp),
            )
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = onFetch, modifier = Modifier.weight(1f)) {
                    Text("Обновить с сервера")
                }
                OutlinedButton(onClick = onRefresh, modifier = Modifier.weight(1f)) {
                    Text("Из файла")
                }
            }
        }
        item("stats-madness") {
            StatToggleRow(
                "Безумие",
                statSettings.madness,
                statProgress.madnessUsed,
                statProgress.madnessLimit,
                statProgress.madnessRemaining,
            ) { onStatChange(statSettings.copy(madness = it)) }
        }
        item("stats-aggression") {
            StatToggleRow(
                "Агрессия",
                statSettings.aggression,
                statProgress.aggressionUsed,
                statProgress.aggressionLimit,
                statProgress.aggressionRemaining,
            ) { onStatChange(statSettings.copy(aggression = it)) }
        }
        item("stats-rage") {
            StatToggleRow(
                "Ярость",
                statSettings.rage,
                statProgress.rageUsed,
                statProgress.rageLimit,
                statProgress.rageRemaining,
            ) { onStatChange(statSettings.copy(rage = it)) }
        }
    }
}

@Composable
private fun UpgradeCurrencyPicker(title: String, selected: String, onSelect: (String) -> Unit) {
    Column(modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
        Text(title, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            upgradeCurrencyChoices.forEach { (code, label) ->
                val active = selected == code
                Text(
                    label,
                    modifier = Modifier.clickable { onSelect(code) },
                    color = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
    }
}

@Composable
private fun GearCard(item: GearItem, currency: String, onToggle: (Boolean) -> Unit) {
    Card(modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp)) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Checkbox(
                checked = item.picked && !item.locked,
                onCheckedChange = { if (!item.locked) onToggle(it) },
                enabled = !item.locked,
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(item.name, style = MaterialTheme.typography.titleMedium)
                val cost = item.cost?.let { "$it ${upgradeCurrencyShort(currency)}" } ?: "цена не пришла"
                val worn = if (item.equipped) ", надет" else ""
                val locked = if (item.locked) " · максимум, не надет" else ""
                Text("${item.level}/${item.maxLevel}, $cost$worn$locked", style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

@Composable
fun MutagenTab(
    enabled: Boolean,
    targets: Map<String, Int>,
    log: List<String>,
    onChange: (Boolean, Map<String, Int>) -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .navigationBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 12.dp),
    ) {
        Text(
            "5 катализаторов уровня ниже дают 1 выше. За раз до 50 штук → 10. Максимум — уровень 20. Ранг S только выпадает.",
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.padding(vertical = 8.dp),
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Включить крафт катализаторов", modifier = Modifier.weight(1f), fontWeight = FontWeight.SemiBold)
            Switch(checked = enabled, onCheckedChange = { onChange(it, targets) })
        }
        Spacer(Modifier.height(8.dp))
        mutagenTypes.forEach { letter ->
            val level = targets[letter]
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(letter, modifier = Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                IconButton(onClick = { onChange(enabled, stepTarget(targets, letter, -1)) }) {
                    Text("−", style = MaterialTheme.typography.titleLarge)
                }
                Text(
                    level?.toString() ?: "—",
                    modifier = Modifier.padding(horizontal = 8.dp),
                    fontWeight = FontWeight.SemiBold,
                )
                IconButton(onClick = { onChange(enabled, stepTarget(targets, letter, 1)) }) {
                    Text("+", style = MaterialTheme.typography.titleLarge)
                }
            }
        }
        Text("Улучшать до", style = MaterialTheme.typography.bodySmall)
        ChannelJournal("Журнал", log)
    }
}

@Composable
private fun StatToggleRow(
    label: String,
    enabled: Boolean,
    used: Int,
    limit: Int,
    remaining: Int,
    onChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(checked = enabled, onCheckedChange = onChange)
        Text(label, modifier = Modifier.weight(1f))
        Text(
            statProgressLabel(used, limit, remaining),
            fontWeight = FontWeight.SemiBold,
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}

@Composable
fun DiceTab(
    settings: DiceSettings,
    log: List<String>,
    onChange: (DiceSettings) -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .navigationBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 12.dp),
    ) {
        Text(
            "Вне боёв. Перебросы и лимиты берутся из ответа сервера. Приоритетные комбинации перебрасываются, если есть шанс.",
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.padding(vertical = 8.dp),
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Включить кости", modifier = Modifier.weight(1f), fontWeight = FontWeight.SemiBold)
            Switch(checked = settings.enabled, onCheckedChange = { onChange(settings.copy(enabled = it)) })
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Checkbox(checked = settings.freePlay, onCheckedChange = { onChange(settings.copy(freePlay = it)) })
            Text("Бесплатная игра в сутки")
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Checkbox(checked = settings.paidPlay, onCheckedChange = { onChange(settings.copy(paidPlay = it)) })
            Text("Игра за баксы")
        }
        if (settings.paidPlay) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Количество платных игр")
                Spacer(Modifier.weight(1f))
                IconButton(onClick = { onChange(settings.copy(paidCount = (settings.paidCount - 1).coerceAtLeast(0))) }) {
                    Text("−", style = MaterialTheme.typography.titleLarge)
                }
                Text(settings.paidCount.toString(), fontWeight = FontWeight.SemiBold)
                IconButton(onClick = { onChange(settings.copy(paidCount = settings.paidCount + 1)) }) {
                    Text("+", style = MaterialTheme.typography.titleLarge)
                }
            }
        }
        Text("Приоритетные комбинации", fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 8.dp))
        val combos = defaultDiceCombos
        combos.forEach { combo ->
            val on = combo in settings.priorityCombos
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(
                    checked = on,
                    onCheckedChange = { checked ->
                        val next = settings.priorityCombos.toMutableSet()
                        if (checked) next.add(combo) else next.remove(combo)
                        onChange(settings.copy(priorityCombos = next))
                    },
                )
                Text(combo)
            }
        }
        ChannelJournal("Журнал", log)
    }
}

@Composable
fun PvpTab(
    settings: PvpSettings,
    combatRating: Long?,
    log: List<String>,
    onChange: (PvpSettings) -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .navigationBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 12.dp),
    ) {
        Text(
            "Автобои PVP между циклами боссов. Ищется противник с +30 рейтинга, при необходимости список обновляется.",
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.padding(vertical = 8.dp),
        )
        Text("Боевой рейтинг: ${fmtCount(combatRating)}", fontWeight = FontWeight.SemiBold)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Включить PVP", modifier = Modifier.weight(1f), fontWeight = FontWeight.SemiBold)
            Switch(checked = settings.enabled, onCheckedChange = { onChange(settings.copy(enabled = it)) })
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Checkbox(checked = settings.buyEnergyPills, onCheckedChange = { onChange(settings.copy(buyEnergyPills = it)) })
            Text("Покупать попытки за пилюли")
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Checkbox(checked = settings.buyMedkits, onCheckedChange = { onChange(settings.copy(buyMedkits = it)) })
            Text("Докупать большие аптечки")
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Макс. обновлений списка")
            Spacer(Modifier.weight(1f))
            IconButton(onClick = { onChange(settings.copy(maxRefreshes = (settings.maxRefreshes - 1).coerceAtLeast(0))) }) {
                Text("−", style = MaterialTheme.typography.titleLarge)
            }
            Text(settings.maxRefreshes.toString(), fontWeight = FontWeight.SemiBold)
            IconButton(onClick = { onChange(settings.copy(maxRefreshes = settings.maxRefreshes + 1)) }) {
                Text("+", style = MaterialTheme.typography.titleLarge)
            }
        }
        ChannelJournal("Журнал", log)
    }
}

@Composable
fun SessionDropTab(lines: List<String>) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .navigationBarsPadding()
            .padding(horizontal = 12.dp),
    ) {
        Text(
            "Уникальный дроп за текущую сессию бота (сбрасывается при новом запуске).",
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.padding(vertical = 8.dp),
        )
        ChannelJournal("Дроп сессии", lines, startOpen = true)
    }
}

private fun stepTarget(targets: Map<String, Int>, letter: String, delta: Int): Map<String, Int> {
    val current = targets[letter]
    val next = when {
        current == null && delta > 0 -> 2
        current == null -> null
        else -> current + delta
    }
    val kept = targets.toMutableMap()
    when {
        next == null || next < 2 -> kept.remove(letter)
        next > 20 -> kept[letter] = 20
        else -> kept[letter] = next
    }
    return kept
}
