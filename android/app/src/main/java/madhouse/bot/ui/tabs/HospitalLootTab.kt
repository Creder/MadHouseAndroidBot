package madhouse.bot.ui.tabs

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import madhouse.bot.ui.components.ChannelJournal
import madhouse.bot.ui.components.HintTitle

@Composable
fun HospitalLootTab(lines: List<String>) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .navigationBarsPadding()
            .padding(horizontal = 12.dp),
    ) {
        HintTitle(
            title = "Дроп",
            hint = "Уникальный дроп лечебницы за текущую сессию бота (сбрасывается при новом запуске).",
        )
        ChannelJournal("Дроп сессии", lines, startOpen = true)
    }
}
