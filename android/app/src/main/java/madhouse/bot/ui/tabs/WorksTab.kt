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
