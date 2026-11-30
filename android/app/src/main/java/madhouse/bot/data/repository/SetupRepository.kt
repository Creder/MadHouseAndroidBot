package madhouse.bot.data.repository

import android.content.Context
import android.net.Uri
import madhouse.bot.auth.hasGameAuthSetup
import madhouse.bot.auth.parseTelegramJson
import madhouse.bot.auth.readTelegramFields
import madhouse.bot.auth.readToken
import madhouse.bot.auth.tokenFile
import madhouse.bot.auth.writeTelegramJson
import madhouse.bot.data.JsonFiles
import madhouse.bot.data.SetupSnapshot
import org.json.JSONObject
import java.io.File

class SetupRepository(
    private val context: Context,
    private val configRepo: ConfigRepository,
    private val bossDbRepo: BossDatabaseRepository,
    private val worksGearRepo: WorksGearRepository,
    private val afterDataImport: () -> Unit,
) {
    val configFile get() = configRepo.file
    val databaseFile get() = bossDbRepo.file
    val worksFile get() = worksGearRepo.worksFile

    fun readSetupSnapshot(): SetupSnapshot {
        val root = context.filesDir
        val token = readToken(tokenFile(root))
        val initFile = File(root, "init_data.txt")
        val db = LocalJson.read(databaseFile)
        val bosses = db?.optJSONArray("bosses")
        return SetupSnapshot(
            telegram = readTelegramFields(root),
            telegramReady = parseTelegramJson(
                telegramConfigFile(root).takeIf { it.isFile }?.readText().orEmpty(),
            ) != null,
            hasToken = token.isNotBlank() && !token.startsWith("paste "),
            hasInitData = initFile.isFile && initFile.readText(Charsets.UTF_8).trim().contains("hash="),
            hasConfig = configRepo.file.isFile,
            hasDatabase = databaseFile.isFile && (bosses?.length() ?: 0) > 0,
            bossCount = bosses?.length() ?: 0,
            canAuthenticate = hasGameAuthSetup(root),
        )
    }

    fun saveTelegramFields(apiId: String, apiHash: String, phone: String, bot: String): String? {
        val id = apiId.trim().toIntOrNull()?.takeIf { it > 0 }
            ?: return "Укажи корректный api_id"
        val hash = apiHash.trim()
        if (hash.length < 8) return "Укажи api_hash"
        writeTelegramJson(context.filesDir, id, hash, phone.trim().ifBlank { null }, bot)
        return null
    }

    fun importTelegramJson(uri: Uri): String? {
        val text = context.contentResolver.openInputStream(uri)?.use {
            it.readBytes().toString(Charsets.UTF_8)
        } ?: return "Файл не открылся"
        return saveTelegramJsonText(text)
    }

    fun saveTelegramJsonText(text: String): String? {
        val cfg = parseTelegramJson(text) ?: return "Нужны api_id и api_hash в JSON"
        writeTelegramJson(context.filesDir, cfg.apiId, cfg.apiHash, cfg.phone, cfg.bot)
        return null
    }

    fun saveGameTokenText(text: String): String? {
        val token = text.trim()
        if (token.isEmpty() || token.startsWith("paste ")) return "Пустой или негодный ключ"
        context.filesDir.resolve("token.txt").writeText(token + "\n", Charsets.UTF_8)
        return null
    }

    fun saveInitDataText(text: String): String? {
        val initData = text.trim()
        if (!initData.contains("hash=")) return "Строка должна содержать подписанный initData (hash=)"
        File(context.filesDir, "init_data.txt").writeText(initData + "\n", Charsets.UTF_8)
        return null
    }

    fun importConfigText(text: String): String? = importJsonText(configRepo.file, "bosses", text)

    fun importDatabaseText(text: String): String? = importJsonText(databaseFile, "bosses", text)

    fun importConfig(uri: Uri): String? = import(uri, configRepo.file, "bosses")

    fun importDatabase(uri: Uri): String? = import(uri, databaseFile, "bosses")

    fun importWorks(uri: Uri): String? = import(uri, worksFile, "works")

    fun importToken(uri: Uri): String? {
        val text = context.contentResolver.openInputStream(uri)?.use {
            it.readBytes().toString(Charsets.UTF_8).trim()
        } ?: return "Файл не открылся"
        if (text.isEmpty() || text.startsWith("paste ")) {
            return "Пустой или негодный ключ"
        }
        context.filesDir.resolve("token.txt").writeText(text + "\n", Charsets.UTF_8)
        return null
    }

    private fun importJsonText(target: File, requiredKey: String?, text: String): String? {
        val parsed = try {
            JSONObject(text.trim())
        } catch (_: Exception) {
            return "Это не JSON"
        }
        if (requiredKey != null && parsed.optJSONArray(requiredKey) == null) {
            return "В файле нет списка $requiredKey"
        }
        JsonFiles.writeAtomic(target, text.trim())
        afterDataImport()
        return null
    }

    private fun import(uri: Uri, target: File, requiredKey: String): String? {
        val text = context.contentResolver.openInputStream(uri)?.use { it.readBytes().toString(Charsets.UTF_8) }
            ?: return "Файл не открылся"
        val parsed = try {
            JSONObject(text)
        } catch (_: Exception) {
            return "Это не JSON"
        }
        if (parsed.optJSONArray(requiredKey) == null) {
            return "В файле нет списка $requiredKey"
        }
        JsonFiles.writeAtomic(target, text.trim())
        afterDataImport()
        return null
    }

    private fun telegramConfigFile(root: File): File = File(root, "telegram.json")
}