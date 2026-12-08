package madhouse.bot.ui.tabs

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import madhouse.bot.data.HospitalCrewPick
import madhouse.bot.data.HospitalCrewView
import madhouse.bot.data.HospitalSnapshot
import madhouse.bot.data.formatHospitalClock
import madhouse.bot.data.formatHospitalCut
import madhouse.bot.data.formatHospitalDuration
import madhouse.bot.data.hospitalDurationLabel
import madhouse.bot.data.hospitalSortieProducts
import madhouse.bot.data.hospitalTitle
import madhouse.bot.data.resolveSortieDuration
import madhouse.bot.data.resolveSortieProduct
import madhouse.bot.data.unlockedSortieDurations
import madhouse.bot.ui.components.ChannelJournal
import madhouse.bot.ui.components.ChoiceRow

@Composable
fun HospitalCrewsTab(
    crews: Map<Int, HospitalCrewPick>,
    snapshot: HospitalSnapshot,
    log: List<String>,
    refreshing: Boolean,
    onRefresh: () -> Unit,
    onPick: (Int, HospitalCrewPick) -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .navigationBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 12.dp),
    ) {
        Text(
            "На базе бригада срезает урон боссов. В вылазке ищет ресурс оружия: дольше срок — больше добычи. Открытые сроки зависят от уровня ворот.",
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.padding(vertical = 8.dp),
        )
        Button(onClick = onRefresh, enabled = !refreshing, modifier = Modifier.fillMaxWidth()) {
            Text(if (refreshing) "Обновляю…" else "Обновить комнаты")
        }
        ChannelJournal("Журнал", log)
        val gate = snapshot.gate
        if (!snapshot.loaded) {
            Text(
                "Бригады появятся после обновления.",
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(bottom = 8.dp),
            )
        } else {
            val cut = if (gate.totalCut > 0) ", сейчас срезают ${formatHospitalCut(gate.totalCut)}" else ""
            Text(
                "Ворота ур. ${gate.level}$cut",
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(vertical = 8.dp),
            )
        }
        val shown = if (gate.crews.isNotEmpty()) gate.crews else List(3) { index ->
            HospitalCrewView(
                index = index,
                unlockLevel = madhouse.bot.data.hospitalCrewUnlockLevels.getOrElse(index) { 1 },
                unlocked = false,
                state = "locked",
                productId = "",
                amount = 0,
                durationMs = 0,
                endsAt = "",
                postCut = 0.0,
                fighters = emptyList(),
            )
        }
        shown.forEach { crew ->
            CrewCard(
                crew = crew,
                gateLevel = gate.level,
                loaded = snapshot.loaded,
                pick = crews[crew.index] ?: HospitalCrewPick(),
                onPick = { onPick(crew.index, it) },
            )
        }
    }
}

@Composable
private fun CrewCard(
    crew: HospitalCrewView,
    gateLevel: Int,
    loaded: Boolean,
    pick: HospitalCrewPick,
    onPick: (HospitalCrewPick) -> Unit,
) {
    Card(modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "Бригада ${crew.index + 1}",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f),
                )
                if (crew.unlocked && crew.postCut > 0 && crew.state == "post") {
                    Text("−${formatHospitalCut(crew.postCut)}", fontWeight = FontWeight.SemiBold)
                }
            }
            if (crew.fighters.isNotEmpty()) {
                Text(crew.fighters.joinToString(", "), style = MaterialTheme.typography.bodySmall)
            }
            Text(crewStatus(crew, loaded), style = MaterialTheme.typography.bodySmall)
            if (loaded && !crew.unlocked) {
                Text(
                    "Откроется на ${crew.unlockLevel} ур. ворот. Настройку можно сохранить заранее.",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Отправлять в вылазку", modifier = Modifier.weight(1f))
                Switch(checked = pick.enabled, onCheckedChange = { onPick(pick.copy(enabled = it)) })
            }
            val productId = resolveSortieProduct(pick.productId)
            ChoiceRow(
                title = "Ресурс",
                choices = hospitalSortieProducts.map { it.id to sortieLabel(it.id, it.alias) },
                selected = productId,
                onPick = { onPick(pick.copy(productId = it)) },
            )
            val level = if (loaded && gateLevel > 0) gateLevel else 1
            val open = unlockedSortieDurations(level)
            if (open.isEmpty()) {
                Text("Сроки вылазки ещё не загружены", style = MaterialTheme.typography.bodySmall)
            } else {
                val duration = resolveSortieDuration(pick.durationMs, level)
                ChoiceRow(
                    title = "Срок",
                    choices = open.map { it.ms.toString() to hospitalDurationLabel(it) },
                    selected = duration.toString(),
                    onPick = { code ->
                        val ms = code.toLongOrNull() ?: return@ChoiceRow
                        onPick(pick.copy(durationMs = ms))
                    },
                )
                if (pick.durationMs <= 0) {
                    Text(
                        "Срок не выбран — берём самый долгий открытый",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        }
    }
}

private fun sortieLabel(id: String, alias: String): String =
    if (alias.isBlank()) hospitalTitle(id) else "${hospitalTitle(id)} · $alias"

private fun crewStatus(crew: HospitalCrewView, loaded: Boolean): String {
    if (!loaded) return "Состояние не загружено"
    if (!crew.unlocked) return "Пока закрыта"
    val clock = formatHospitalClock(crew.endsAt)
    val until = if (clock.isBlank()) "" else ", до $clock"
    val cargo = if (crew.productId.isBlank()) "" else " за ${hospitalTitle(crew.productId)}"
    val haul = if (crew.amount > 0) ", ${crew.amount} шт" else ""
    val length = if (crew.durationMs > 0) {
        " на ${formatHospitalDuration((crew.durationMs / 1000).toInt())}"
    } else {
        ""
    }
    return when (crew.state) {
        "out" -> "В вылазке$cargo$length$haul$until"
        "back" -> "Вернулась$cargo$haul, заберём добычу"
        "raid" -> "В рейде, вылазку не трогаем"
        else -> "На базе${if (crew.postCut > 0) ", срезает ${formatHospitalCut(crew.postCut)} урона" else ""}"
    }
}
