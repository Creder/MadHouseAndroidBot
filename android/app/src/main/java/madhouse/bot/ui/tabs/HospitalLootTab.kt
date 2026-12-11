package madhouse.bot.ui.tabs

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import madhouse.bot.ui.components.ChannelJournal

@Composable
fun HospitalLootTab(lines: List<String>) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .navigationBarsPadding()
            .padding(horizontal = 12.dp),
    ) {
        Text(
            "Уникальный дроп лечебницы за текущую сессию бота (сбрасывается при новом запуске).",
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.padding(vertical = 8.dp),
        )
        ChannelJournal("Дроп сессии", lines, startOpen = true)
    }
}
