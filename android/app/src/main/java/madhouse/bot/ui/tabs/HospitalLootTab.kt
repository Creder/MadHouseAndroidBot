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
import madhouse.bot.data.HospitalBossCatalog
import madhouse.bot.data.hospitalUniqueLabel
import madhouse.bot.ui.components.ChannelJournal

@Composable
fun HospitalLootTab(
    catalog: HospitalBossCatalog,
    drops: List<String>,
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
        Text(
            "Уникальный лут лечебницы: куски одежды, тату и трофей. Сверху — что выпало в эту сессию. Ниже — что ещё осталось по боссам.",
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.padding(vertical = 8.dp),
        )
        ChannelJournal("Дроп сессии", drops, startOpen = true)
        Button(onClick = onRefresh, enabled = !refreshing, modifier = Modifier.fillMaxWidth()) {
            Text(if (refreshing) "Сканирую…" else "Скан боссов")
        }
        if (!catalog.loaded) {
            Text(
                "Каталог ещё не прочитан. Нажми «Скан боссов».",
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(vertical = 8.dp),
            )
            return@Column
        }
        val bosses = catalog.floors.flatMap { it.bosses }.filter { it.uniques.isNotEmpty() }
        if (bosses.isEmpty()) {
            Text(
                "Уникального лута в каталоге нет.",
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(vertical = 8.dp),
            )
            return@Column
        }
        bosses.forEach { boss ->
            val done = boss.allUniqueCollected()
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp),
                colors = CardDefaults.cardColors(
                    containerColor = if (done) Color(0xFFE8F5E9) else MaterialTheme.colorScheme.surfaceContainerLow,
                ),
            ) {
                Column(modifier = Modifier.padding(12.dp)) {
                    Text(
                        boss.name,
                        style = MaterialTheme.typography.titleMedium,
                        color = if (done) Color(0xFF1B5E20) else MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        boss.uniqueCountLine(),
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = if (done) FontWeight.SemiBold else FontWeight.Normal,
                        color = if (done) Color(0xFF2E7D32) else MaterialTheme.colorScheme.onSurface,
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
                }
            }
        }
    }
}
