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
import androidx.compose.runtime.mutableLongStateOf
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
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import madhouse.bot.data.BossStashLink
import madhouse.bot.data.MutagenChestCard
import madhouse.bot.data.formatChestDuration
import madhouse.bot.data.statusLine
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
fun MutagenTab(
    enabled: Boolean,
    targets: Map<String, Int>,
    log: List<String>,
    chests: List<MutagenChestCard>,
    onChange: (Boolean, Map<String, Int>) -> Unit,
    onRefreshChests: () -> Unit,
) {
    val subPager = rememberPagerState(pageCount = { 2 })
    val scope = rememberCoroutineScope()
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    val pages = listOf("Улучшение", "Ящики")
    LaunchedEffect(subPager.currentPage) {
        if (subPager.currentPage == 1) onRefreshChests()
    }
    LaunchedEffect(chests.any { it.readyAtUtc != null }) {
        if (chests.none { it.readyAtUtc != null }) return@LaunchedEffect
        while (true) {
            now = System.currentTimeMillis()
            delay(1_000)
        }
    }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .navigationBarsPadding(),
    ) {
        TabRow(selectedTabIndex = subPager.currentPage) {
            pages.forEachIndexed { index, title ->
                Tab(
                    selected = subPager.currentPage == index,
                    onClick = { scope.launch { subPager.animateScrollToPage(index) } },
                    text = { Text(title) },
                )
            }
        }
        HorizontalPager(state = subPager, modifier = Modifier.fillMaxSize()) { page ->
            when (page) {
                0 -> MutagenCraftPage(enabled, targets, log, onChange)
                else -> MutagenChestsPage(chests, now, log)
            }
        }
    }
}

@Composable
private fun MutagenCraftPage(
    enabled: Boolean,
    targets: Map<String, Int>,
    log: List<String>,
    onChange: (Boolean, Map<String, Int>) -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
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
private fun MutagenChestsPage(
    chests: List<MutagenChestCard>,
    nowMillis: Long,
    log: List<String>,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 12.dp),
    ) {
        Text(
            "Пока бот запущен, открываются и забираются отдельно от боёв. Ускорение за баксы не покупается.",
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.padding(vertical = 8.dp),
        )
        if (chests.isEmpty()) {
            Text("Сундуки ещё не прочитаны.", style = MaterialTheme.typography.bodySmall)
        }
        chests.forEach { card ->
            ChestCard(card, nowMillis)
        }
        ChannelJournal("Журнал", log)
    }
}

@Composable
private fun ChestCard(card: MutagenChestCard, nowMillis: Long) {
    val missing = card.ornaments.filter { !it.owned }
    val owned = card.ornaments.filter { it.owned }
    Card(modifier = Modifier
        .fillMaxWidth()
        .padding(bottom = 8.dp)) {
        Column(modifier = Modifier.padding(12.dp)) {
            Text("Сундук ${card.type} · ${card.name}", fontWeight = FontWeight.SemiBold)
            Text(card.statusLine(nowMillis), style = MaterialTheme.typography.bodySmall)
            if (card.openDurationSeconds > 0) {
                Text(
                    "Открытие ${formatChestDuration(card.openDurationSeconds)}",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            if (card.ornaments.isEmpty()) {
                Text("Список орнамента не пришёл.", style = MaterialTheme.typography.bodySmall)
            } else {
                Spacer(Modifier.height(6.dp))
                Text(
                    if (missing.isEmpty()) "Орнамент · всё выбито"
                    else "Орнамент · осталось ${missing.size} из ${card.ornamentTotal}",
                    fontWeight = FontWeight.SemiBold,
                    style = MaterialTheme.typography.bodySmall,
                )
                missing.forEach { piece ->
                    Text("зона ${piece.zoneId}", style = MaterialTheme.typography.bodySmall)
                }
                owned.forEach { piece ->
                    Text(
                        "зона ${piece.zoneId}",
                        color = Color(0xFF2E7D32),
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        }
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
