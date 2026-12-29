package madhouse.bot.ui.tabs

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import madhouse.bot.event.EventFightSettings
import madhouse.bot.event.EventSnapshot
import madhouse.bot.event.ny2027.ny2027BossTitle
import madhouse.bot.event.ny2027.ny2027GiftWonLabels
import madhouse.bot.ui.components.ChannelJournal
import madhouse.bot.ui.components.HintTitle

private val pieceUnlocked = Color(0xFF2E7D32)

@Composable
fun EventTab(
    settings: EventFightSettings,
    snapshot: EventSnapshot,
    fightLine: String,
    sessionKills: Int,
    log: List<String>,
    refreshing: Boolean,
    onSettings: (EventFightSettings) -> Unit,
    onRefresh: () -> Unit,
) {
    var lootDialog by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .navigationBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 12.dp),
    ) {
        HintTitle(
            title = "Эвент",
            hint = "Бой с Сантой и рулетка «Подарок Санты» работают отдельно. Рулетка: при наличии бесплатных открытий они тратятся первыми; при выпадении оружия автоспин выключается и приходит уведомление. Лут с босса — в окне «Лут с босса».",
        )
        Text(
            if (snapshot.loaded) {
                "Снежинки: ${snapshot.flakes}" +
                    if (snapshot.giftLoaded) " · купюры эвента: ${snapshot.eventDollar}" else ""
            } else {
                "Снежинки ещё не прочитаны"
            },
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(bottom = 4.dp),
        )
        if (snapshot.loaded && snapshot.active) {
            Button(
                onClick = { lootDialog = true },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 4.dp),
            ) {
                Text("Лут с босса и одежда")
            }
            Text(
                "${ny2027BossTitle(snapshot.evil)} · ${snapshot.bossHealth}/${snapshot.bossMaxHealth}" +
                    if (snapshot.participantCount > 0) " · игроков ${snapshot.participantCount}" else "",
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(top = 4.dp),
            )
            Text(
                "Аптечки: 10% ${snapshot.heal10}, полные ${snapshot.healFull}",
                style = MaterialTheme.typography.bodySmall,
            )
            Text("Побед за сессию: $sessionKills", style = MaterialTheme.typography.bodySmall)
        } else if (snapshot.error.isNotBlank()) {
            Text(snapshot.error, style = MaterialTheme.typography.bodySmall)
        }
        if (fightLine.isNotBlank()) {
            Text(
                fightLine,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(vertical = 8.dp),
            )
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Checkbox(
                checked = settings.enabled,
                onCheckedChange = { onSettings(settings.copy(enabled = it)) },
            )
            Text("Бить Санту")
        }

        Text(
            "Рулетка подарков",
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(top = 8.dp, bottom = 4.dp),
        )
        if (snapshot.giftLoaded) {
            val freeHint = if (snapshot.giftFree > 0) {
                " · бесплатно: ${snapshot.giftFree}"
            } else {
                ""
            }
            Text(
                "Стоимость: ${snapshot.giftCostFlakes} снеж. или ${snapshot.giftCostDollar} купюр$freeHint",
                style = MaterialTheme.typography.bodySmall,
            )
        }
        Text(
            "Валюта платных спинов",
            style = MaterialTheme.typography.labelMedium,
            modifier = Modifier.padding(top = 4.dp),
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            RadioButton(
                selected = settings.giftCurrency != "dollar",
                onClick = { onSettings(settings.copy(giftCurrency = "flakes")) },
            )
            Text("Снежинки", modifier = Modifier.padding(end = 12.dp))
            RadioButton(
                selected = settings.giftCurrency == "dollar",
                onClick = { onSettings(settings.copy(giftCurrency = "dollar")) },
            )
            Text("Купюры эвента")
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Checkbox(
                checked = settings.giftSpinEnabled,
                onCheckedChange = { onSettings(settings.copy(giftSpinEnabled = it)) },
            )
            Text("Автоспин рулетки")
        }
        if (snapshot.giftLoaded && snapshot.giftWon.isNotEmpty()) {
            Text(
                "Получено за эвент (рулетка)",
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(top = 8.dp, bottom = 4.dp),
            )
            ny2027GiftWonLabels.forEach { (key, label) ->
                val amount = snapshot.giftWon[key] ?: 0
                if (amount > 0) {
                    Text(
                        "$label: $amount",
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = if (key == "sack") FontWeight.SemiBold else FontWeight.Normal,
                        color = if (key == "sack") pieceUnlocked else MaterialTheme.colorScheme.onSurface,
                    )
                }
            }
        } else if (snapshot.giftLoaded) {
            Text("Рулетка: статистика пока пустая", style = MaterialTheme.typography.bodySmall)
        }
        Button(
            onClick = onRefresh,
            enabled = !refreshing,
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 8.dp),
        ) {
            Text(if (refreshing) "Обновляю…" else "Обновить эвент")
        }
        ChannelJournal("Эвент", log, startOpen = true)
    }

    if (lootDialog) {
        AlertDialog(
            onDismissRequest = { lootDialog = false },
            title = { Text("Лут с босса") },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    if (snapshot.bonusRules.isNotEmpty()) {
                        Text(
                            "Бонусы (${snapshot.bonusChancePercent}%): " +
                                "${snapshot.bonusDropsToday}/${snapshot.bonusDropsLimit} сегодня",
                            style = MaterialTheme.typography.bodySmall,
                        )
                        Text(
                            snapshot.bonusRules.joinToString(" · ") { rule ->
                                val count = snapshot.bonusCounts[rule.type] ?: 0
                                "${rule.name}: $count (бот)"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(bottom = 8.dp),
                        )
                    }
                    if (snapshot.setPieces.isNotEmpty()) {
                        Text(
                            "Одежда Санты",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(bottom = 4.dp),
                        )
                        snapshot.setPieces.forEach { piece ->
                            Text(
                                if (piece.unlocked) "${piece.name} · выбито" else piece.name,
                                style = MaterialTheme.typography.bodySmall,
                                color = if (piece.unlocked) pieceUnlocked else MaterialTheme.colorScheme.onSurface,
                            )
                        }
                    }
                    if (snapshot.bonusRules.isEmpty() && snapshot.setPieces.isEmpty()) {
                        Text("Нет данных — нажми «Обновить эвент».", style = MaterialTheme.typography.bodySmall)
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { lootDialog = false }) {
                    Text("Закрыть")
                }
            },
        )
    }
}