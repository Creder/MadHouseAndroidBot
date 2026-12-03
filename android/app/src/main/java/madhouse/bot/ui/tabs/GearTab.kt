package madhouse.bot.ui.tabs

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import kotlinx.coroutines.launch
import madhouse.bot.data.BossStashLink
import madhouse.bot.data.DiceSettings
import madhouse.bot.data.GearItem
import madhouse.bot.data.PvpSettings
import madhouse.bot.data.StatUpgradeProgress
import madhouse.bot.data.StatUpgradeSettings
import madhouse.bot.data.StashSet
import madhouse.bot.data.WorkFloor
import madhouse.bot.data.WorkRow
import madhouse.bot.data.defaultDiceCombos
import madhouse.bot.data.groupStash
import madhouse.bot.data.mutagenTypes
import madhouse.bot.data.stashSource
import madhouse.bot.data.stashSummary
import madhouse.bot.data.statProgressLabel
import madhouse.bot.data.upgradeCurrencyChoices
import madhouse.bot.data.upgradeCurrencyShort
import madhouse.bot.ui.components.ChannelJournal
import madhouse.bot.ui.fmtCount

@Composable
fun GearTab(
    items: List<GearItem>,
    weaponLog: List<String>,
    petLog: List<String>,
    statLog: List<String>,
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
    val subPager = rememberPagerState(pageCount = { 3 })
    val scope = rememberCoroutineScope()
    val gearPages = listOf("Оружие", "Питомцы", "Статы")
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
                    log = weaponLog,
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
                    log = petLog,
                    onScan = onScan,
                    onCurrency = onPetCurrency,
                    onToggle = onToggle,
                )
                else -> StatsUpgradePage(
                    statSettings = statSettings,
                    statProgress = statProgress,
                    onStatChange = onStatChange,
                    log = statLog,
                    onRefresh = onRefreshStatProgress,
                    onFetch = onFetchStatProgress,
                )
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
    log: List<String>,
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
        item("$kind-log") {
            ChannelJournal(if (kind == "weapon") "Журнал оружия" else "Журнал питомцев", log)
        }
    }
}

@Composable
private fun StatsUpgradePage(
    statSettings: StatUpgradeSettings,
    statProgress: StatUpgradeProgress,
    log: List<String>,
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
        item("stats-log") {
            ChannelJournal("Журнал статов", log)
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
