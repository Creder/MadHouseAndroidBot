package madhouse.bot.data

import org.json.JSONObject
import java.io.File
import java.nio.charset.StandardCharsets

object JsonFiles {
    fun writeAtomic(file: File, text: String) {
        val body = if (text.endsWith("\n")) text else "$text\n"
        file.parentFile?.mkdirs()
        val tmp = File(file.parentFile, file.name + ".tmp")
        tmp.writeText(body, StandardCharsets.UTF_8)
        if (!tmp.renameTo(file)) {
            file.writeText(body, StandardCharsets.UTF_8)
        }
    }

    fun writeJson(file: File, root: JSONObject, indent: Int = 2, unescapeUnicode: Boolean = false) {
        var text = root.toString(indent)
        if (unescapeUnicode) {
            text = unescapeJsonUnicode(text)
        }
        writeAtomic(file, text)
    }

    fun unescapeJsonUnicode(text: String): String =
        Regex("""\\u([0-9a-fA-F]{4})""").replace(text) { match ->
            match.groupValues[1].toInt(16).toChar().toString()
        }
}