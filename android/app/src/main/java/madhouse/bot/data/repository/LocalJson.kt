package madhouse.bot.data.repository

import org.json.JSONObject
import java.io.File
import java.nio.charset.StandardCharsets

object LocalJson {
    fun read(file: File): JSONObject? {
        if (!file.isFile) return null
        return try {
            JSONObject(file.readText(StandardCharsets.UTF_8))
        } catch (_: Exception) {
            null
        }
    }
}