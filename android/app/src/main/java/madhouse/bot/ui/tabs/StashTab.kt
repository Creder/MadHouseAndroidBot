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
