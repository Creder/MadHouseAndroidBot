package madhouse.bot.ui.tabs

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import madhouse.bot.data.GameStats

@Composable
fun StatsTab(
    stats: GameStats,
    refreshing: Boolean,
    onRefresh: () -> Unit,
) {
    LaunchedEffect(Unit) {
        if (!stats.loaded && !refreshing) onRefresh()
    }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .navigationBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text("Статистика", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        Button(onClick = onRefresh, enabled = !refreshing, modifier = Modifier.fillMaxWidth()) {
            Text(if (refreshing) "Обновляю…" else "Обновить")
        }
        if (stats.error.isNotBlank()) {
            Text(stats.error, color = MaterialTheme.colorScheme.error)
        }
        if (!stats.loaded) {
            Text("Цифры появятся после обновления.", style = MaterialTheme.typography.bodySmall)
            return@Column
        }
        Text("Одежда", fontWeight = FontWeight.SemiBold)
        Text("Куплено: ${stats.purchasedClothing}")
        Text("Всего в гардеробе: ${stats.ownedClothing}")
        Text("Усилено катализатором: ${stats.enhancedClothing}")
        if (stats.catalysts.isEmpty()) {
            Text("Катализаторы на одежде не стоят", style = MaterialTheme.typography.bodySmall)
        } else {
            stats.catalysts.forEach { row ->
                Text("${row.label}: ${row.count}")
            }
        }
        Text("Банки крови", fontWeight = FontWeight.SemiBold)
        Text(
            if (stats.bottlesOpened != null) "Открыто банок: ${stats.bottlesOpened}"
            else "Открыто банок: сервер не отдал счётчик",
        )
        Text("Банок сейчас: ${stats.bottlesHeld}")
        Text("Кусков выбито: ${stats.piecesOwned}")
        Text("Кусков осталось: ${stats.piecesLeft}")
        Text(
            if (stats.dropChance.isNotBlank()) "Шанс одежды из банки: ${stats.dropChance}"
            else "Шанс одежды из банки: сервер не отдал",
        )
        stats.sets.forEach { set ->
            Text("${set.name}: ${set.owned} из ${set.total}", style = MaterialTheme.typography.bodySmall)
        }
    }
}
