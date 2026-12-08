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
import madhouse.bot.data.HospitalCraftPick
import madhouse.bot.data.HospitalCraftSettings
import madhouse.bot.data.HospitalProductView
import madhouse.bot.data.HospitalSnapshot
import madhouse.bot.data.formatHospitalClock
import madhouse.bot.data.hospitalCraftProducts
import madhouse.bot.data.hospitalOrderReady
import madhouse.bot.data.hospitalPackLabel
import madhouse.bot.data.resolveHospitalAmount
import madhouse.bot.ui.components.ChannelJournal
import madhouse.bot.ui.components.ChoiceRow

@Composable
fun HospitalCraftTab(
    settings: HospitalCraftSettings,
    snapshot: HospitalSnapshot,
    log: List<String>,
    refreshing: Boolean,
    onRefresh: () -> Unit,
    onPick: (String, HospitalCraftPick) -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .navigationBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 12.dp),
    ) {
        Text(
            "За время — пока бот запущен и не в бою. Пачка берётся из комнаты. За ресурсы собирается всё, что уже есть, сразу и без очереди. Зелёнка, бинт и капельница делят одну комнату только на время.",
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.padding(vertical = 8.dp),
        )
        Button(onClick = onRefresh, enabled = !refreshing, modifier = Modifier.fillMaxWidth()) {
            Text(if (refreshing) "Обновляю…" else "Обновить комнаты")
        }
        ChannelJournal("Журнал", log)
        if (!snapshot.loaded) {
            Text(
                "Пачки появятся после обновления комнат.",
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(bottom = 8.dp),
            )
        }
        hospitalCraftProducts.forEach { spec ->
            val product = snapshot.products.find { it.id == spec.id }
            val pick = settings.pick(spec.id)
            HospitalCraftCard(
                title = spec.title,
                alias = spec.alias,
                product = product,
                loaded = snapshot.loaded,
                pick = pick,
                onPick = { onPick(spec.id, it) },
            )
        }
    }
}

@Composable
private fun HospitalCraftCard(
    title: String,
    alias: String,
    product: HospitalProductView?,
    loaded: Boolean,
    pick: HospitalCraftPick,
    onPick: (HospitalCraftPick) -> Unit,
) {
    Card(modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    if (alias.isNotBlank()) {
                        Text(alias, style = MaterialTheme.typography.bodySmall)
                    }
                }
                if (product != null) {
                    Text("×${product.count}", fontWeight = FontWeight.SemiBold)
                }
            }
            Text(statusLine(product, loaded), style = MaterialTheme.typography.bodySmall)
            if (product != null) {
                Text("Ресурсов для сборки: ${product.ingredientHave}", style = MaterialTheme.typography.bodySmall)
            }
            val order = product?.order
            if (order != null) {
                Text(orderLine(order), style = MaterialTheme.typography.bodySmall)
            }
            if (product?.upgradingTo != null) {
                val clock = formatHospitalClock(product.upgradeEndsAt)
                val until = if (clock.isBlank()) "" else " до $clock"
                Text("Комната улучшается до ${product.upgradingTo} ур.$until", style = MaterialTheme.typography.bodySmall)
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Собирать за время", modifier = Modifier.weight(1f))
                Switch(
                    checked = pick.enabled,
                    onCheckedChange = { onPick(pick.copy(enabled = it)) },
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Собирать за ресурсы", modifier = Modifier.weight(1f))
                Switch(
                    checked = pick.resources,
                    onCheckedChange = { onPick(pick.copy(resources = it)) },
                )
            }
            if (product == null || product.packs.isEmpty()) {
                Text(
                    if (product != null && !product.unlocked) {
                        "Откроется с ${product.unlockLevel} ур. комнаты"
                    } else {
                        "Пачки комнаты ещё нет"
                    },
                    style = MaterialTheme.typography.bodySmall,
                )
            } else {
                val amounts = product.packs.map { it.amount }
                val resolved = resolveHospitalAmount(pick.amount, amounts)
                ChoiceRow(
                    title = "Пачка",
                    choices = product.packs.map { it.amount.toString() to hospitalPackLabel(it) },
                    selected = resolved.toString(),
                    onPick = { code ->
                        val amount = code.toIntOrNull() ?: return@ChoiceRow
                        onPick(pick.copy(amount = amount))
                    },
                )
                if (pick.amount > 0 && pick.amount != resolved) {
                    Text(
                        "В настройках ${pick.amount} шт, комната сейчас отдаёт $resolved",
                        style = MaterialTheme.typography.bodySmall,
                    )
                } else if (pick.amount <= 0) {
                    Text(
                        "Пачка не выбрана — берём максимальную из комнаты",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        }
    }
}

private fun statusLine(product: HospitalProductView?, loaded: Boolean): String {
    if (!loaded) return "Комната не загружена"
    if (product == null) return "В ответе сервера этой комнаты нет"
    val level = if (product.roomLevel > 0) "ур. ${product.roomLevel}" else "уровень неизвестен"
    val lock = if (product.unlocked) "" else ", закрыта до ${product.unlockLevel} ур."
    return "Комната $level$lock"
}

private fun orderLine(order: madhouse.bot.data.HospitalOrderView): String {
    val clock = formatHospitalClock(order.endsAt)
    val until = if (clock.isBlank()) "" else ", до $clock"
    return if (hospitalOrderReady(order)) {
        "Пачка ${order.amount} шт готова$until"
    } else {
        "Идёт ${order.made}/${order.amount}$until"
    }
}
