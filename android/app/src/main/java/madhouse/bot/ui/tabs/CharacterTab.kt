package madhouse.bot.ui.tabs

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import madhouse.bot.engine.domain.PlayerCard
import madhouse.bot.ui.components.ChannelJournal
import madhouse.bot.ui.fmtCount

@Composable
fun CharacterTab(
    card: PlayerCard,
    mainLog: List<String>,
    running: Boolean,
    engineRunning: Boolean,
    engineActivity: String,
    hospitalFight: String = "",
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
                append(
                    when {
                        !engineRunning -> "стоит"
                        engineActivity.isNotBlank() && engineActivity != "Стоит" -> engineActivity
                        else -> "работает"
                    },
                )
                if (hospitalFight.isNotBlank()) {
                    append(" · ")
                    append(hospitalFight)
                }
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
