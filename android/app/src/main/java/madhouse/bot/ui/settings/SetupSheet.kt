package madhouse.bot.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import madhouse.bot.auth.TelegramPrompt
import madhouse.bot.data.SetupSnapshot
import madhouse.bot.data.TelegramFields
import madhouse.bot.ui.components.MultilineField
import madhouse.bot.ui.components.TextFieldLike

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SetupSheet(
    setup: SetupSnapshot,
    onDismiss: () -> Unit,
    onSaveTelegram: (TelegramFields) -> Unit,
    onSaveTelegramJson: (String) -> Unit,
    onSaveToken: (String) -> Unit,
    onSaveInitData: (String) -> Unit,
    onSaveConfigText: (String) -> Unit,
    onSaveDatabaseText: (String) -> Unit,
    onImportConfig: () -> Unit,
    onImportDatabase: () -> Unit,
    onImportToken: () -> Unit,
    onImportTelegram: () -> Unit,
    onImportWorks: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var apiId by remember(setup) { mutableStateOf(setup.telegram.apiId) }
    var apiHash by remember(setup) { mutableStateOf(setup.telegram.apiHash) }
    var phone by remember(setup) { mutableStateOf(setup.telegram.phone) }
    var bot by remember(setup) { mutableStateOf(setup.telegram.bot) }
    var telegramJsonPaste by remember { mutableStateOf("") }
    var tokenPaste by remember { mutableStateOf("") }
    var initDataPaste by remember { mutableStateOf("") }
    var configPaste by remember { mutableStateOf("") }
    var databasePaste by remember { mutableStateOf("") }
    var showHash by remember { mutableStateOf(false) }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text("Настройки и данные", style = MaterialTheme.typography.titleLarge)
            SetupStatusLine("Вход в игру", setup.canAuthenticate)
            SetupStatusLine("Telegram (TDLib)", setup.telegramReady)
            SetupStatusLine("Ключ token.txt", setup.hasToken)
            SetupStatusLine("База боссов (${setup.bossCount})", setup.hasDatabase)

            Text("Telegram для автоключа", fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 8.dp))
            Text(
                "api_id и api_hash с my.telegram.org. Телефон — для первого входа (код в приложении Telegram).",
                style = MaterialTheme.typography.bodySmall,
            )
            Text("api_id", style = MaterialTheme.typography.bodySmall)
            TextFieldLike(apiId) { apiId = it }
            Text("api_hash", style = MaterialTheme.typography.bodySmall)
            OutlinedTextField(
                value = apiHash,
                onValueChange = { apiHash = it },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                visualTransformation = if (showHash) VisualTransformation.None else PasswordVisualTransformation(),
                trailingIcon = {
                    TextButton(onClick = { showHash = !showHash }) {
                        Text(if (showHash) "Скрыть" else "Показать")
                    }
                },
            )
            Text("телефон +7…", style = MaterialTheme.typography.bodySmall)
            TextFieldLike(phone) { phone = it }
            Text("бот игры (без @)", style = MaterialTheme.typography.bodySmall)
            TextFieldLike(bot) { bot = it }
            Button(
                onClick = { onSaveTelegram(TelegramFields(apiId, apiHash, phone, bot)) },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("Сохранить Telegram")
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedButton(onClick = onImportTelegram, modifier = Modifier.weight(1f)) {
                    Text("Импорт telegram.json")
                }
            }
            Text("Или вставь JSON", style = MaterialTheme.typography.bodySmall)
            MultilineField(telegramJsonPaste, minLines = 3) { telegramJsonPaste = it }
            OutlinedButton(
                onClick = { onSaveTelegramJson(telegramJsonPaste) },
                modifier = Modifier.fillMaxWidth(),
                enabled = telegramJsonPaste.isNotBlank(),
            ) {
                Text("Сохранить JSON Telegram")
            }

            HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
            Text("Ключ игры (JWT)", fontWeight = FontWeight.SemiBold)
            Text(
                "Можно вставить готовый ключ вместо автовхода через Telegram.",
                style = MaterialTheme.typography.bodySmall,
            )
            MultilineField(tokenPaste, minLines = 2) { tokenPaste = it }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                Button(
                    onClick = { onSaveToken(tokenPaste) },
                    modifier = Modifier.weight(1f),
                    enabled = tokenPaste.isNotBlank(),
                ) {
                    Text("Сохранить ключ")
                }
                OutlinedButton(onClick = onImportToken, modifier = Modifier.weight(1f)) {
                    Text("Из файла")
                }
            }

            Text("initData (опционально)", fontWeight = FontWeight.SemiBold)
            Text(
                "Одна строка initData с hash= — обмен на ключ без TDLib.",
                style = MaterialTheme.typography.bodySmall,
            )
            MultilineField(initDataPaste, minLines = 2) { initDataPaste = it }
            OutlinedButton(
                onClick = { onSaveInitData(initDataPaste) },
                modifier = Modifier.fillMaxWidth(),
                enabled = initDataPaste.isNotBlank(),
            ) {
                Text("Сохранить initData")
            }

            HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
            Text("Файлы бота", fontWeight = FontWeight.SemiBold)
            Text(
                "Можно вставить JSON или выбрать файл. Пустой конфиг создаётся сам; боссы — по базе или скану.",
                style = MaterialTheme.typography.bodySmall,
            )
            Text("boss_clicker.json", fontWeight = FontWeight.SemiBold)
            MultilineField(configPaste, minLines = 2) { configPaste = it }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                Button(
                    onClick = { onSaveConfigText(configPaste) },
                    modifier = Modifier.weight(1f),
                    enabled = configPaste.isNotBlank(),
                ) {
                    Text("Сохранить")
                }
                OutlinedButton(onClick = onImportConfig, modifier = Modifier.weight(1f)) {
                    Text("Файл")
                }
            }
            Text("boss_drops.json", fontWeight = FontWeight.SemiBold)
            MultilineField(databasePaste, minLines = 2) { databasePaste = it }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                Button(
                    onClick = { onSaveDatabaseText(databasePaste) },
                    modifier = Modifier.weight(1f),
                    enabled = databasePaste.isNotBlank(),
                ) {
                    Text("Сохранить")
                }
                OutlinedButton(onClick = onImportDatabase, modifier = Modifier.weight(1f)) {
                    Text("Файл")
                }
            }
            OutlinedButton(onClick = onImportWorks, modifier = Modifier.fillMaxWidth()) {
                Text("Импорт works.json")
            }
            Spacer(Modifier.height(12.dp))
        }
    }
}

@Composable
fun TelegramLoginDialog(
    prompt: TelegramPrompt,
    onSubmit: (String) -> Unit,
    onCancel: () -> Unit,
) {
    var value by remember(prompt) { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text(prompt.title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(prompt.hint)
                OutlinedTextField(
                    value = value,
                    onValueChange = { value = it },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = !prompt.secret,
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onSubmit(value) }) { Text("OK") }
        },
        dismissButton = {
            TextButton(onClick = onCancel) { Text("Отмена") }
        },
    )
}

@Composable
private fun SetupStatusLine(title: String, ok: Boolean) {
    Text(
        (if (ok) "✓" else "○") + " $title",
        color = if (ok) Color(0xFF2E7D32) else MaterialTheme.colorScheme.onSurfaceVariant,
        style = MaterialTheme.typography.bodyMedium,
    )
}