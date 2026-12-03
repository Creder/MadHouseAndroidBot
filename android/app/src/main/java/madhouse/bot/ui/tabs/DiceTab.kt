package madhouse.bot.ui.tabs

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Checkbox
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import madhouse.bot.data.CasinoCombo
import madhouse.bot.data.CasinoPiece
import madhouse.bot.data.DiceSettings
import madhouse.bot.data.PokerSettings
import madhouse.bot.ui.components.ChannelJournal
import madhouse.bot.ui.fmtCount

private val unlockedColor = Color(0xFF2E7D32)

@Composable
fun CasinoTab(
    dice: DiceSettings,
    poker: PokerSettings,
    bucks: Long?,
    diceRewards: List<CasinoCombo>,
    pokerRewards: List<CasinoCombo>,
    chipPrice: Int?,
    diceLog: List<String>,
    pokerLog: List<String>,
    onDice: (DiceSettings) -> Unit,
    onPoker: (PokerSettings) -> Unit,
    onRefresh: () -> Unit,
) {
    var page by rememberSaveable { mutableIntStateOf(0) }
    LaunchedEffect(Unit) { onRefresh() }
    Column(modifier = Modifier.fillMaxSize()) {
        TabRow(selectedTabIndex = page) {
            Tab(selected = page == 0, onClick = { page = 0 }, text = { Text("Кости") })
            Tab(selected = page == 1, onClick = { page = 1 }, text = { Text("Покер") })
        }
        if (page == 0) {
            DicePage(dice, bucks, diceRewards, diceLog, onDice)
        } else {
            PokerPage(poker, bucks, chipPrice, pokerRewards, pokerLog, onPoker)
        }
    }
}

@Composable
private fun DicePage(
    settings: DiceSettings,
    bucks: Long?,
    rewards: List<CasinoCombo>,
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
        BalanceLine(bucks)
        Text(
            "Бесплатная — раз в сутки. Игра за баксы идёт сразу, как бесплатная уже сыграна, и уменьшает счётчик. Если бесплатная ещё доступна, она играется отдельно и в счётчик не входит.",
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
            CountRow("Количество платных игр", settings.paidCount) {
                onChange(settings.copy(paidCount = it))
            }
        }
        ComboList(
            title = "Приоритетные комбинации",
            rewards = rewards,
            selected = settings.priorityCombos,
            empty = "Таблица наград появится после входа в игру",
        ) { id, checked ->
            onChange(settings.copy(priorityCombos = settings.priorityCombos.toggled(id, checked)))
        }
        ChannelJournal("Журнал костей", log)
    }
}

@Composable
private fun PokerPage(
    settings: PokerSettings,
    bucks: Long?,
    chipPrice: Int?,
    rewards: List<CasinoCombo>,
    log: List<String>,
    onChange: (PokerSettings) -> Unit,
) {
    val price = chipPrice?.let { "$it баксов" } ?: "цену пришлёт сервер"
    Column(
        modifier = Modifier
            .fillMaxSize()
            .navigationBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 12.dp),
    ) {
        BalanceLine(bucks)
        Text(
            "Фишка покупается за $price перед игрой, если её нет. Счётчик — число раздач. Обмен карты берётся из exchangesRemaining.",
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.padding(vertical = 8.dp),
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Включить покер", modifier = Modifier.weight(1f), fontWeight = FontWeight.SemiBold)
            Switch(checked = settings.enabled, onCheckedChange = { onChange(settings.copy(enabled = it)) })
        }
        CountRow("Количество игр", settings.paidCount) {
            onChange(settings.copy(paidCount = it))
        }
        ComboList(
            title = "Приоритетные комбинации",
            rewards = rewards,
            selected = settings.priorityCombos,
            empty = "Таблица наград появится после входа в игру",
        ) { id, checked ->
            onChange(settings.copy(priorityCombos = settings.priorityCombos.toggled(id, checked)))
        }
        ChannelJournal("Журнал покера", log)
    }
}

@Composable
private fun BalanceLine(bucks: Long?) {
    Text(
        "Баксы: ${bucks?.let { fmtCount(it) } ?: "—"}",
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier.padding(top = 8.dp),
    )
}

@Composable
private fun CountRow(label: String, count: Int, onChange: (Int) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label)
        Spacer(Modifier.weight(1f))
        IconButton(onClick = { onChange((count - 1).coerceAtLeast(0)) }) {
            Text("−", style = MaterialTheme.typography.titleLarge)
        }
        Text(count.toString(), fontWeight = FontWeight.SemiBold)
        IconButton(onClick = { onChange(count + 1) }) {
            Text("+", style = MaterialTheme.typography.titleLarge)
        }
    }
}

@Composable
private fun ComboList(
    title: String,
    rewards: List<CasinoCombo>,
    selected: Set<String>,
    empty: String,
    onToggle: (String, Boolean) -> Unit,
) {
    Text(title, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 8.dp))
    if (rewards.isEmpty()) {
        Text(empty, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(vertical = 4.dp))
        return
    }
    rewards.forEach { combo ->
        ComboRow(combo, combo.id in selected) { checked -> onToggle(combo.id, checked) }
    }
}

@Composable
private fun ComboRow(combo: CasinoCombo, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Checkbox(checked = checked, onCheckedChange = onCheckedChange)
        Column(modifier = Modifier.weight(1f).padding(top = 10.dp)) {
            Text(combo.title, fontWeight = FontWeight.Medium)
            Text(combo.reward, style = MaterialTheme.typography.bodySmall)
            if (combo.pieces.isNotEmpty()) {
                Text(piecesText(combo.pieces), style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

private fun piecesText(pieces: List<CasinoPiece>) = buildAnnotatedString {
    pieces.forEachIndexed { index, piece ->
        if (index > 0) append(" · ")
        val label = if (piece.total > 1) "${piece.label} ${piece.unlocked}/${piece.total}" else piece.label
        if (piece.done) {
            withStyle(SpanStyle(color = unlockedColor)) { append(label) }
        } else {
            append(label)
        }
    }
}

private fun Set<String>.toggled(combo: String, checked: Boolean): Set<String> {
    val next = toMutableSet()
    if (checked) next.add(combo) else next.remove(combo)
    return next
}
