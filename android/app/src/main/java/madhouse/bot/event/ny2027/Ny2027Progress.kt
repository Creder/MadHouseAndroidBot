package madhouse.bot.event.ny2027

import org.json.JSONObject
import java.io.File

internal object Ny2027Progress {
    private const val FILE_NAME = "event_bonus_progress.json"

    fun loadCounts(filesDir: File, resetsAt: String): Map<String, Int> {
        if (resetsAt.isBlank()) return emptyMap()
        val root = read(filesDir)
        if (root.optString("resetsAt") != resetsAt) return emptyMap()
        val node = root.optJSONObject("counts") ?: return emptyMap()
        val out = linkedMapOf<String, Int>()
        node.keys().forEach { key ->
            out[key] = node.optInt(key, 0)
        }
        return out
    }

    fun recordReceipt(filesDir: File, resetsAt: String, receipt: JSONObject) {
        if (resetsAt.isBlank()) return
        val bonus = receipt.optJSONArray("bonus") ?: return
        if (bonus.length() == 0) return
        val root = read(filesDir)
        val counts = if (root.optString("resetsAt") == resetsAt) {
            root.optJSONObject("counts") ?: JSONObject()
        } else {
            JSONObject()
        }
        for (index in 0 until bonus.length()) {
            val row = bonus.optJSONObject(index) ?: continue
            val type = row.optString("type").trim().ifBlank { row.optString("name").trim() }
            if (type.isBlank()) continue
            val add = row.optInt("amount", 1).coerceAtLeast(1)
            counts.put(type, counts.optInt(type, 0) + add)
        }
        root.put("resetsAt", resetsAt)
        root.put("counts", counts)
        write(filesDir, root)
    }

    private fun read(filesDir: File): JSONObject {
        val file = File(filesDir, FILE_NAME)
        if (!file.isFile) return JSONObject()
        return runCatching { JSONObject(file.readText(Charsets.UTF_8)) }.getOrDefault(JSONObject())
    }

    private fun write(filesDir: File, root: JSONObject) {
        File(filesDir, FILE_NAME).writeText(root.toString(), Charsets.UTF_8)
    }
}