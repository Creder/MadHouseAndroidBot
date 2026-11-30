package madhouse.bot.data.repository

import java.io.File

class WorksGearRepository(filesDir: File) {
    val worksFile: File = File(filesDir, "works.json")
    val gearFile: File = File(filesDir, "gear.json")
    val stashFile: File = File(filesDir, "stash.json")

    fun readWorks() = LocalJson.read(worksFile)
    fun readGear() = LocalJson.read(gearFile)
    fun readStash() = LocalJson.read(stashFile)
}