package madhouse.bot.data.repository

import madhouse.bot.data.JsonFiles
import java.io.File

class BossDatabaseRepository(filesDir: File) {
    val file: File = File(filesDir, "boss_drops.json")

    fun read() = LocalJson.read(file)

    fun ensureBootstrap() {
        if (!file.isFile) {
            JsonFiles.writeAtomic(file, """{"bosses":[]}""")
        }
    }
}