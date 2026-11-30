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
