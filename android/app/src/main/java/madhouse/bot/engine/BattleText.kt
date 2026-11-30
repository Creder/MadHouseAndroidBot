package madhouse.bot.engine

import madhouse.bot.data.BattleParticipant
import madhouse.bot.data.BattleSnapshot

fun parseBattlePanel(text: String): BattleSnapshot {
    if (text.startsWith("Сейчас нет активного боя")) {
        return BattleSnapshot()
    }
    var bossName: String? = null
    var bossHealth: Int? = null
    var bossMaxHealth: Int? = null
    var elapsed: String? = null
    val people = mutableListOf<BattleParticipant>()
    var inPlayers = false
    for (raw in text.lines()) {
        val line = raw.trim()
        when {
            line.startsWith("Бой:") -> bossName = line.removePrefix("Бой:").trim()
            line.startsWith("Здоровье босса:") -> {
                val body = line.removePrefix("Здоровье босса:").trim()
                val parts = body.split("/")
                if (parts.size == 2) {
                    bossHealth = parts[0].replace(" ", "").toIntOrNull()
                    bossMaxHealth = parts[1].replace(" ", "").toIntOrNull()
                }
            }
            line.startsWith("В бою:") -> elapsed = line.removePrefix("В бою:").trim()
            line == "Игроки:" -> inPlayers = true
            inPlayers && line.startsWith("·") -> people.add(parseParticipant(line))
        }
    }
    return BattleSnapshot(
        bossName = bossName,
        bossHealth = bossHealth,
        bossMaxHealth = bossMaxHealth,
        elapsedLabel = elapsed,
        participants = people,
    )
}

private fun parseParticipant(line: String): BattleParticipant {
    val leader = ", лидер" in line
    val chunk = line.removePrefix("·").trim().removeSuffix(", лидер")
    var name = chunk
    var hp: Int? = null
    var maxHp: Int? = null
    var dmg: Int? = null
    val hpIdx = chunk.indexOf(", HP ")
    if (hpIdx >= 0) {
        name = chunk.substring(0, hpIdx).trim()
        val tail = chunk.substring(hpIdx + 5)
        val dmgIdx = tail.indexOf(", урон ")
        val hpPart = if (dmgIdx >= 0) tail.substring(0, dmgIdx) else tail
        val slash = hpPart.indexOf('/')
        if (slash > 0) {
            hp = hpPart.substring(0, slash).trim().toIntOrNull()
            maxHp = hpPart.substring(slash + 1).trim().toIntOrNull()
        }
        if (dmgIdx >= 0) {
            dmg = tail.substring(dmgIdx + 7).trim().toIntOrNull()
        }
    }
    return BattleParticipant(name = name, health = hp, maxHealth = maxHp, damageDealt = dmg, leader = leader)
}
