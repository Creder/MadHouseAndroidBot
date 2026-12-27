package madhouse.bot.ui.tabs

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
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
import madhouse.bot.data.approachLabels
import madhouse.bot.data.HospitalBossCatalog
import madhouse.bot.data.HospitalBossPick
import madhouse.bot.data.HospitalBossView
import madhouse.bot.data.HospitalFightSettings
import madhouse.bot.data.HospitalSnapshot
import madhouse.bot.data.formatHospitalDuration
import madhouse.bot.data.hospitalTitle
import madhouse.bot.data.inviteLabels
import madhouse.bot.data.hospitalUniqueLabel
import madhouse.bot.data.killsLine
import madhouse.bot.data.labelOf
import madhouse.bot.data.normalizeHospitalDamage
import madhouse.bot.data.sessionKillsLine
import madhouse.bot.data.stopLabels
import madhouse.bot.data.productCount
import madhouse.bot.ui.components.ChannelJournal
import madhouse.bot.ui.components.ChoiceRow
import madhouse.bot.ui.components.HintButton
import madhouse.bot.ui.components.HintTitle

private const val hospitalBossHint =
    "Бои идут параллельно основной игре. На каждом боссе отдельно: ходить по приглашениям или создавать бой самому. Сначала берём приглашение на босса из очереди, и только если таких нет — создаём бой на выбранных. Друзей зовём только в свой бой, сразу после создания и дальше раз в 31 секунду, пока у босса больше половины здоровья. Входим, если суммарный урон Скальпеля, Аминазина и Электрошока закрывает выбранный процент здоровья этого босса. В бою сначала тратится более слабое. В чужой комнате должно быть место и до конца больше 3 минут. Когда уникальный лут собран, босс снимается с очереди."

@Composable
fun HospitalBossesTab(
    settings: HospitalFightSettings,
    catalog: HospitalBossCatalog,
    snapshot: HospitalSnapshot,
    log: List<String>,
    refreshing: Boolean,
    onRefresh: () -> Unit,
    onFight: (Int) -> Unit,
    onBoostShock: (Boolean) -> Unit,
    onBoostMedicine: (Boolean) -> Unit,
    onPick: (Int, HospitalBossPick) -> Unit,
    onClearQueue: () -> Unit,
    fightLine: String = "",
    sessionKills: Map<Int, Int> = emptyMap(),
    floorExpanded: SnapshotStateMap<Int, Boolean>,
) {
    var edited by remember { mutableStateOf<HospitalBossView?>(null) }
    var confirmClearQueue by remember { mutableStateOf(false) }
    var showSettings by remember { mutableStateOf(false) }
    val queuedBosses = catalog.floors.flatMap { it.bosses }.filter { settings.boss(it.id).enabled }
    val queueCount = queuedBosses.size
    Column(
        modifier = Modifier
            .fillMaxSize()
            .navigationBarsPadding()
            .padding(horizontal = 12.dp),
    ) {
        HintTitle(title = "Боссы", hint = hospitalBossHint)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            OutlinedButton(onClick = { showSettings = true }, modifier = Modifier.weight(1f)) {
                Text("Общее")
            }
            OutlinedButton(
                onClick = onRefresh,
                enabled = !refreshing,
                modifier = Modifier.weight(1f),
            ) {
                Text(if (refreshing) "Сканирую…" else "Скан боссов")
            }
        }
        if (fightLine.isNotBlank()) {
            Text(
                fightLine,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(vertical = 8.dp),
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                "В очереди: $queueCount",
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
                        "Снимется «В очереди» у всех боссов лечебницы ($queueCount). " +
                            "Текущий бой, если идёт, доиграет; новых боссов бот не возьмёт.",
                    )
                },
                confirmButton = {
                    TextButton(
                        onClick = {
                            onClearQueue()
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
        ChannelJournal("Бои лечебницы", log)
        if (!catalog.loaded) {
            Text(
                "Карточки появятся после скана.",
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(bottom = 8.dp),
            )
        }
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            catalog.floors.forEach { floor ->
                val floorOpen = floorExpanded[floor.floor] ?: false
                val queued = floor.bosses.count { settings.boss(it.id).enabled }
                item(key = "floor-${floor.floor}-${floor.title}") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { floorExpanded[floor.floor] = !floorOpen }
                            .padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            floor.title + if (floor.isOpen) "" else " · закрыт",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                        )
                        Spacer(Modifier.weight(1f))
                        if (queued > 0) {
                            Text(
                                "в очереди $queued",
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
                    floor.bosses.forEach { boss ->
                        item(key = "boss-${boss.id}") {
                            HospitalBossCard(
                                boss = boss,
                                pick = settings.boss(boss.id),
                                sessionKills = sessionKills[boss.id] ?: 0,
                                onClick = { edited = boss },
                            )
                        }
                    }
                }
            }
        }
    }
    edited?.let { boss ->
        HospitalBossSheet(
            boss = boss,
            pick = settings.boss(boss.id),
            sessionKills = sessionKills[boss.id] ?: 0,
            onDismiss = { edited = null },
            onSave = { pick ->
                onPick(boss.id, pick)
                edited = null
            },
        )
    }
    if (showSettings) {
        HospitalFightSettingsSheet(
            settings = settings,
            snapshot = snapshot,
            onDismiss = { showSettings = false },
            onFight = onFight,
            onBoostShock = onBoostShock,
            onBoostMedicine = onBoostMedicine,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun HospitalFightSettingsSheet(
    settings: HospitalFightSettings,
    snapshot: HospitalSnapshot,
    onDismiss: () -> Unit,
    onFight: (Int) -> Unit,
    onBoostShock: (Boolean) -> Unit,
    onBoostMedicine: (Boolean) -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val weaponLine = if (!snapshot.loaded) {
        "Склад ещё не прочитан"
    } else {
        listOf("scalpel", "syringe", "shock").joinToString("\n") { id ->
            val count = snapshot.productCount(id)
            val hit = snapshot.products.find { it.id == id }?.damage ?: 0
            val hitText = if (hit > 0) ", удар $hit" else ""
            "${hospitalTitle(id)} на складе: $count$hitText"
        }
    }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(
            modifier = Modifier
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 12.dp),
        ) {
            Text("Общее", style = MaterialTheme.typography.titleLarge)
            Spacer(Modifier.height(12.dp))
            ChoiceRow(
                "Входить, если хватает на",
                listOf("3" to "3% здоровья", "10" to "10% здоровья"),
                normalizeHospitalDamage(settings.damagePercent).toString(),
            ) { code ->
                onFight(code.toIntOrNull() ?: 3)
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(checked = settings.boostShock, onCheckedChange = onBoostShock)
                Text("Усиление шокером", modifier = Modifier.weight(1f))
                HintButton(
                    title = "Усиление шокером",
                    text = "Раз в минуту, пока не набран процент: удар Электрошоком x1. Перегрузка поднимает шанс крита на минуту.",
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(checked = settings.boostMedicine, onCheckedChange = onBoostMedicine)
                Text("Усиление аптечкой", modifier = Modifier.weight(1f))
                HintButton(
                    title = "Усиление аптечкой",
                    text = "В начале боя один удар слабейшей пушкой, чтобы упало здоровье, затем медикамент. Дальше аптечка без этого удара: на нуле здоровья и когда минутное усиление закончилось, пока не набран процент.",
                )
            }
            Text(
                weaponLine,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(top = 8.dp, bottom = 16.dp),
            )
        }
    }
}

@Composable
private fun HospitalBossCard(
    boss: HospitalBossView,
    pick: HospitalBossPick,
    sessionKills: Int,
    onClick: () -> Unit,
) {
    var lootOpen by remember(boss.id) { mutableStateOf(false) }
    val done = boss.allUniqueCollected()
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 6.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (done) Color(0xFFE8F5E9) else MaterialTheme.colorScheme.surfaceContainerLow,
        ),
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Column(modifier = Modifier.fillMaxWidth().clickable(onClick = onClick)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        boss.name,
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.weight(1f),
                        color = if (done) Color(0xFF1B5E20) else MaterialTheme.colorScheme.onSurface,
                    )
                    if (pick.enabled) Text("в очереди", color = MaterialTheme.colorScheme.primary)
                }
                Text(killsLine(boss.wins))
                Text(sessionKillsLine(sessionKills))
                Text(
                    boss.uniqueCountLine(),
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = if (done) FontWeight.SemiBold else FontWeight.Normal,
                    color = if (done) Color(0xFF2E7D32) else MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    "${groupDigits(boss.health)} HP · ${formatHospitalDuration(boss.fightSeconds)}" +
                        if (boss.isOpen) "" else " · закрыт",
                    style = MaterialTheme.typography.bodySmall,
                )
                if (pick.enabled) {
                    HorizontalDivider(modifier = Modifier.padding(vertical = 6.dp))
                    Text(
                        if (pick.approach == "solo") {
                            "${labelOf(approachLabels, pick.approach)} · ${labelOf(inviteLabels, pick.invite)}"
                        } else {
                            labelOf(approachLabels, pick.approach)
                        },
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Text(labelOf(stopLabels, pick.stop), style = MaterialTheme.typography.bodySmall)
                } else {
                    Text("Не в очереди — включи в настройках", style = MaterialTheme.typography.bodySmall)
                }
            }
            TextButton(onClick = { lootOpen = true }) { Text("Лут") }
        }
    }
    if (lootOpen) {
        AlertDialog(
            onDismissRequest = { lootOpen = false },
            confirmButton = { TextButton(onClick = { lootOpen = false }) { Text("Закрыть") } },
            title = { Text(boss.name) },
            text = {
                Column(
                    modifier = Modifier
                        .heightIn(max = 420.dp)
                        .verticalScroll(rememberScrollState()),
                ) {
                    if (boss.uniques.isNotEmpty()) {
                        Text(
                            "Лут · осталось ${boss.remaining.size} из ${boss.uniques.size}",
                            fontWeight = FontWeight.SemiBold,
                        )
                        boss.remaining.forEach { item ->
                            Text(hospitalUniqueLabel(item), style = MaterialTheme.typography.bodySmall)
                        }
                        boss.unlocked.forEach { item ->
                            Text(
                                hospitalUniqueLabel(item),
                                color = Color(0xFF2E7D32),
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                        Spacer(Modifier.height(8.dp))
                    }
                    if (boss.lootLines.isNotEmpty()) {
                        Text("С босса", fontWeight = FontWeight.SemiBold)
                        boss.lootLines.forEach { line ->
                            Text(line, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                    if (boss.uniques.isEmpty() && boss.lootLines.isEmpty()) {
                        Text("Нет данных. Нажми «Скан боссов».")
                    }
                }
            },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun HospitalBossSheet(
    boss: HospitalBossView,
    pick: HospitalBossPick,
    sessionKills: Int,
    onDismiss: () -> Unit,
    onSave: (HospitalBossPick) -> Unit,
) {
    var enabled by remember(boss.id) { mutableStateOf(pick.enabled) }
    var approach by remember(boss.id) { mutableStateOf(if (pick.approach == "solo") "solo" else "invites") }
    var invite by remember(boss.id) {
        mutableStateOf(if (pick.invite == "all" || pick.invite == "clan") pick.invite else "none")
    }
    var stop by remember(boss.id) { mutableStateOf(pick.stop) }
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(
            modifier = Modifier
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 12.dp),
        ) {
            Text(boss.name, style = MaterialTheme.typography.titleLarge)
            Text(killsLine(boss.wins))
            Text(sessionKillsLine(sessionKills))
            Spacer(Modifier.height(12.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(checked = enabled, onCheckedChange = { enabled = it })
                Text("В очереди")
            }
            ChoiceRow("Ходить", approachLabels, approach) { approach = it }
            if (approach == "solo") {
                ChoiceRow("Приглашать", inviteLabels, invite) { invite = it }
            }
            ChoiceRow("Остановка", stopLabels, stop) { stop = it }
            Button(
                onClick = {
                    onSave(HospitalBossPick(enabled = enabled, approach = approach, invite = invite, stop = stop))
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

private fun groupDigits(value: Int): String =
    value.toString().reversed().chunked(3).joinToString(" ").reversed()
