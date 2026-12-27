package madhouse.bot.ui.boss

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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateMap
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import madhouse.bot.BossViewModel
import madhouse.bot.data.BossRow
import madhouse.bot.data.GlobalSettings
import madhouse.bot.data.allUniqueDropsCollected
import madhouse.bot.data.approachLabels
import madhouse.bot.data.catalystLines
import madhouse.bot.data.dropLabel
import madhouse.bot.data.inviteLabels
import madhouse.bot.data.killsLine
import madhouse.bot.data.labelOf
import madhouse.bot.data.stopLabels
import madhouse.bot.data.uniqueDropCountLine
import madhouse.bot.ui.components.ChannelJournal

@Composable
fun BossList(
    viewModel: BossViewModel,
    floors: List<madhouse.bot.data.FloorGroup>,
    settings: GlobalSettings,
    message: String?,
    running: Boolean,
    engineRunning: Boolean,
    scanningBosses: Boolean,
    toast: String?,
    bossLog: List<String>,
    floorExpanded: androidx.compose.runtime.snapshots.SnapshotStateMap<Int, Boolean>,
    sessionKills: Map<Int, Int> = emptyMap(),
    onGlobals: () -> Unit,
    onBoss: (BossRow) -> Unit,
) {
    var confirmClearQueue by remember { mutableStateOf(false) }
    val queuedBosses = floors.flatMap { floor -> floor.blocks.flatMap { it.bosses } }.filter { it.enabled }
    val queueCount = queuedBosses.size
    val queueUniqueRemaining = queuedBosses.sumOf { it.remaining.size }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 12.dp),
    ) {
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
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    buildString {
                        append("В очереди: ")
                        append(queueCount)
                        if (queueCount > 0) {
                            append(" · лут осталось: ")
                            append(queueUniqueRemaining)
                        }
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.weight(1f),
                )
                TextButton(
                    onClick = { confirmClearQueue = true },
                    enabled = queueCount > 0,
                ) {
                    Text("Сбросить очередь")
                }
            }
            if (confirmClearQueue) {
                AlertDialog(
                    onDismissRequest = { confirmClearQueue = false },
                    title = { Text("Сбросить очередь?") },
                    text = {
                        Text(
                            "Снимется «В очереди» у всех боссов ($queueCount). " +
                                "Текущий бой, если идёт, доиграет; новых боссов бот не возьмёт. " +
                                "Подход и друзья у каждого босса сохранятся.",
                        )
                    },
                    confirmButton = {
                        TextButton(
                            onClick = {
                                viewModel.clearBossQueue()
                                confirmClearQueue = false
                            },
                        ) {
                            Text("Сбросить")
                        }
                    },
                    dismissButton = {
                        TextButton(onClick = { confirmClearQueue = false }) {
                            Text("Отмена")
                        }
                    },
                )
            }
            ChannelJournal(
                title = "Бои и награды",
                lines = bossLog,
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
                                        append(" · лут $queuedDrops")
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
                                BossCard(
                                    boss = boss,
                                    sessionKills = sessionKills[boss.id] ?: 0,
                                    onClick = { onBoss(boss) },
                                )
                            }
                        }
                    }
                }
            }
        }
    }

@Composable
private fun BossCard(boss: BossRow, sessionKills: Int, onClick: () -> Unit) {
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
                Text(madhouse.bot.data.sessionKillsLine(sessionKills))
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
                        "Лут · осталось ${boss.remaining.size} из ${boss.remaining.size + boss.unlocked.size}",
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
