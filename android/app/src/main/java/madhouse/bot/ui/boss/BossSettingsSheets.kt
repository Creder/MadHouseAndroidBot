package madhouse.bot.ui.boss

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import madhouse.bot.data.BossRow
import madhouse.bot.data.GlobalSettings
import madhouse.bot.data.approachLabels
import madhouse.bot.data.medkitCurrencyChoices
import madhouse.bot.data.normalizeMedkitCurrency
import madhouse.bot.data.inviteLabels
import madhouse.bot.data.killsLine
import madhouse.bot.data.parseUsernames
import madhouse.bot.data.stopLabels
import madhouse.bot.ui.components.ChoiceRow
import madhouse.bot.ui.components.TextFieldLike
import madhouse.bot.ui.components.ToggleRow

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BossSettingsSheet(
    boss: BossRow,
    sessionKills: Int = 0,
    onDismiss: () -> Unit,
    onSave: (BossRow) -> Unit,
) {
  var enabled by remember(boss.id) { mutableStateOf(boss.enabled) }
    var approach by remember(boss.id) { mutableStateOf(boss.approach) }
    var invite by remember(boss.id) { mutableStateOf(boss.invite) }
    var stop by remember(boss.id) { mutableStateOf(boss.stop) }
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(
            modifier = Modifier
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 12.dp),
        ) {
            Text(boss.name, style = MaterialTheme.typography.titleLarge)
            Text(killsLine(boss.killCount))
            Text(madhouse.bot.data.sessionKillsLine(sessionKills))
            Spacer(Modifier.height(12.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(checked = enabled, onCheckedChange = { enabled = it })
                Text("В очереди")
            }
            ChoiceRow("Ходить", approachLabels, approach) { approach = it }
            ChoiceRow("Приглашать", inviteLabels, invite) { invite = it }
            ChoiceRow("Остановка", stopLabels, stop) { stop = it }
            Button(
                onClick = {
                    onSave(boss.copy(enabled = enabled, approach = approach, invite = invite, stop = stop))
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 16.dp),
            ) {
                Text("Сохранить")
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GlobalSettingsSheet(
    settings: GlobalSettings,
    onDismiss: () -> Unit,
    onSave: (GlobalSettings) -> Unit,
) {
    var inviteWait by remember { mutableStateOf(settings.inviteWaitSeconds.toString()) }
    var acceptFrom by remember { mutableStateOf(settings.acceptFrom.joinToString(", ")) }
    var acceptInvite by remember { mutableStateOf(settings.acceptFromInvite) }
    var useMedkits by remember { mutableStateOf(settings.useMedkits) }
    var buyMedkits by remember { mutableStateOf(settings.buyMedkits) }
    var buyQty by remember { mutableStateOf(settings.buyQuantity.toString()) }
    var medkitType by remember { mutableStateOf(settings.medkitType) }
    var medkitCurrency by remember { mutableStateOf(normalizeMedkitCurrency(settings.medkitCurrency)) }
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(
            modifier = Modifier
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(20.dp),
        ) {
            Text("Ожидание приглашения, сек", fontWeight = FontWeight.SemiBold)
            TextFieldLike(inviteWait) { inviteWait = it }
            Text("Принимать приглашения от (через запятую)")
            TextFieldLike(acceptFrom) { acceptFrom = it }
            ToggleRow("Приглашать всех друзей в бою", acceptInvite) { acceptInvite = it }
            ToggleRow("Пить аптечку", useMedkits) { useMedkits = it }
            ToggleRow("Докупать аптечки", buyMedkits) { buyMedkits = it }
            Text("Докупать, шт")
            TextFieldLike(buyQty) { buyQty = it }
            ChoiceRow(
                "Тип",
                listOf("heal_10" to "10%", "heal_full" to "100%"),
                medkitType,
            ) { medkitType = it }
            if (buyMedkits) {
                ChoiceRow("Валюта докупки", medkitCurrencyChoices, medkitCurrency) {
                    medkitCurrency = it
                }
            }
            Button(
                onClick = {
                    onSave(
                        GlobalSettings(
                            inviteWaitSeconds = inviteWait.toDoubleOrNull() ?: settings.inviteWaitSeconds,
                            acceptFrom = parseUsernames(acceptFrom),
                            acceptFromInvite = acceptInvite,
                            useMedkits = useMedkits,
                            buyMedkits = buyMedkits,
                            buyQuantity = buyQty.toIntOrNull() ?: settings.buyQuantity,
                            medkitType = medkitType,
                            medkitCurrency = normalizeMedkitCurrency(medkitCurrency),
                            befriend = settings.befriend,
                        ),
                    )
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 16.dp),
            ) {
                Text("Сохранить")
            }
        }
    }
}

