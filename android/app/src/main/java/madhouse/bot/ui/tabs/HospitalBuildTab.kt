package madhouse.bot.ui.tabs

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import madhouse.bot.data.HospitalBuildingView
import madhouse.bot.data.HospitalSnapshot
import madhouse.bot.data.formatHospitalClock
import madhouse.bot.data.formatHospitalDuration
import madhouse.bot.data.hospitalNeedLine
import madhouse.bot.ui.components.ChannelJournal
import madhouse.bot.ui.components.HintTitle

@Composable
fun HospitalBuildTab(
    snapshot: HospitalSnapshot,
    log: List<String>,
    refreshing: Boolean,
    onRefresh: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .navigationBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 12.dp),
    ) {
        HintTitle(
            title = "Постройки",
            hint = "Пока бот запущен, свободный строитель улучшает комнату, для которой хватает ресурсов. Чтобы поднять ворота, мастерскую и другие комнаты на новый уровень, штаб уже должен быть этого уровня. Сам штаб поднимается, когда остальные комнаты уже на предыдущем уровне. Ускорение и покупка строителей не используются. На карточке видны текущий уровень, ресурсы на следующий уровень и срок стройки.",
        )
        Button(onClick = onRefresh, enabled = !refreshing, modifier = Modifier.fillMaxWidth()) {
            Text(if (refreshing) "Обновляю…" else "Обновить комнаты")
        }
        ChannelJournal("Постройки", log)
        val job = snapshot.job
        Text(
            if (job == null) {
                "Сейчас ничего не улучшается"
            } else {
                val clock = formatHospitalClock(job.endsAt)
                "Сейчас улучшается: ${job.title} до ${job.level} ур." +
                    if (clock.isNotBlank()) ", до $clock" else ""
            },
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(vertical = 8.dp),
        )
        if (!snapshot.loaded) {
            Text(
                "Карточки появятся после обновления комнат.",
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(bottom = 8.dp),
            )
        }
        snapshot.buildings.forEach { building ->
            HospitalBuildingCard(building)
        }
    }
}

@Composable
private fun HospitalBuildingCard(building: HospitalBuildingView) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 6.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (building.upgrading) {
                Color(0xFFE3F2FD)
            } else {
                MaterialTheme.colorScheme.surfaceContainerLow
            },
        ),
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Text(building.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Text("Уровень ${building.level}")
            if (building.upgrading) {
                val clock = formatHospitalClock(building.endsAt)
                Text(
                    "Улучшается" + if (clock.isNotBlank()) " до $clock" else "",
                    color = MaterialTheme.colorScheme.primary,
                )
            } else if (building.nextLevel != null) {
                Text("Дальше ${building.nextLevel} ур.", style = MaterialTheme.typography.bodySmall)
                if (building.durationMs > 0) {
                    Text(
                        "Время улучшения: ${formatHospitalDuration((building.durationMs / 1000L).toInt())}",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                building.requirements.forEach { need ->
                    Text(
                        hospitalNeedLine(need),
                        style = MaterialTheme.typography.bodySmall,
                        color = if (need.enough) Color(0xFF2E7D32) else MaterialTheme.colorScheme.onSurface,
                    )
                }
                if (building.blockReason.isNotBlank()) {
                    Text(building.blockReason, style = MaterialTheme.typography.bodySmall)
                } else if (building.ready) {
                    Text("Ресурсов хватает", color = Color(0xFF2E7D32), style = MaterialTheme.typography.bodySmall)
                }
            } else {
                Text("Максимальный уровень", style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}
