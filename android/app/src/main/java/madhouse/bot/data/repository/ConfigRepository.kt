package madhouse.bot.data.repository

import madhouse.bot.data.BotConfig
import madhouse.bot.data.DiceSettings
import madhouse.bot.event.EventFightSettings
import madhouse.bot.data.GlobalSettings
import madhouse.bot.data.HospitalCraftSettings
import madhouse.bot.data.hospitalCraftProducts
import madhouse.bot.data.hospitalCrewUnlockLevels
import madhouse.bot.data.normalizeHospitalDamage
import madhouse.bot.data.normalizeStop
import madhouse.bot.data.JsonConfig
import madhouse.bot.data.JsonFiles
import madhouse.bot.data.normalizeMedkitCurrency
import madhouse.bot.data.PokerSettings
import madhouse.bot.data.PvpSettings
import madhouse.bot.data.StatUpgradeSettings
import madhouse.bot.data.mutagenTypes
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

class ConfigRepository(filesDir: File) {
    val file: File = File(filesDir, BotConfig.FILE_NAME)

    fun read(): JSONObject? = LocalJson.read(file)

    fun write(root: JSONObject) {
        JsonFiles.writeJson(file, root, unescapeUnicode = true)
    }

    fun ensureBootstrap() {
        if (file.isFile) return
        write(
            JSONObject()
                .put("bosses", JSONArray())
                .put("work_ids", JSONArray())
                .put("upgrade_weapons", JSONArray())
                .put("upgrade_pets", JSONArray()),
        )
    }

    fun updateJson(mutator: (JSONObject) -> Unit) {
        val root = read() ?: JSONObject()
        mutator(root)
        write(root)
    }

    fun writeBossConfig(rows: List<madhouse.bot.data.BossRow>, settings: GlobalSettings) {
        updateJson { root ->
            val bosses = JSONArray()
            for (row in rows) {
                if (!row.enabled || row.name.isBlank()) continue
                bosses.put(
                    JSONObject()
                        .put("name", row.name)
                        .put("stop", row.stop)
                        .put("approach", row.approach)
                        .put("invite", row.invite),
                )
            }
            root.put("bosses", bosses)
            root.put("accept_from", settings.acceptFrom.joinToString(", "))
            root.put("accept_from_invite", JsonConfig.yesNo(settings.acceptFromInvite))
            root.put("invite_wait_seconds", jsonNumber(settings.inviteWaitSeconds))
            root.put(
                "medkits",
                JSONObject()
                    .put("use", JsonConfig.yesNo(settings.useMedkits))
                    .put("buy", JsonConfig.yesNo(settings.buyMedkits))
                    .put("buy_quantity", settings.buyQuantity)
                    .put("type", settings.medkitType)
                    .put("buy_currency", normalizeMedkitCurrency(settings.medkitCurrency)),
            )
            root.put("befriend", JsonConfig.yesNo(settings.befriend))
        }
    }

    fun writeDice(next: DiceSettings) {
        updateJson { root ->
            root.put(
                "dice",
                JSONObject()
                    .put("enabled", JsonConfig.yesNo(next.enabled))
                    .put("free", JsonConfig.yesNo(next.freePlay))
                    .put("paid", JsonConfig.yesNo(next.paidPlay))
                    .put("paid_count", next.paidCount)
                    .put("priority_combos", next.priorityCombos.joinToString(",")),
            )
        }
    }

    fun writePoker(next: PokerSettings) {
        updateJson { root ->
            root.put(
                "poker",
                JSONObject()
                    .put("enabled", JsonConfig.yesNo(next.enabled))
                    .put("paid_count", next.paidCount)
                    .put("priority_combos", next.priorityCombos.joinToString(",")),
            )
        }
    }

    fun writeStatUpgrades(next: StatUpgradeSettings) {
        updateJson { root ->
            root.put(
                "character_stats",
                JSONObject()
                    .put("madness", JsonConfig.yesNo(next.madness))
                    .put("aggression", JsonConfig.yesNo(next.aggression))
                    .put("rage", JsonConfig.yesNo(next.rage)),
            )
        }
    }

    fun writeEvent(next: EventFightSettings) {
        updateJson { root ->
            root.put(
                "event",
                JSONObject()
                    .put("enabled", JsonConfig.yesNo(next.enabled))
                    .put("gift_spin_enabled", JsonConfig.yesNo(next.giftSpinEnabled))
                    .put("gift_currency", next.giftCurrency),
            )
        }
    }

    fun writePvp(next: PvpSettings) {
        updateJson { root ->
            root.put(
                "pvp",
                JSONObject()
                    .put("enabled", JsonConfig.yesNo(next.enabled))
                    .put("buy_energy_pills", JsonConfig.yesNo(next.buyEnergyPills))
                    .put("buy_medkits", JsonConfig.yesNo(next.buyMedkits))
                    .put("max_refreshes", next.maxRefreshes),
            )
        }
    }

    fun writeHospital(next: HospitalCraftSettings) {
        updateJson { root ->
            val node = JSONObject()
            for (spec in hospitalCraftProducts) {
                val pick = next.pick(spec.id)
                node.put(
                    spec.id,
                    JSONObject()
                        .put("enabled", JsonConfig.yesNo(pick.enabled))
                        .put("amount", pick.amount.coerceAtLeast(0))
                        .put("resources", JsonConfig.yesNo(pick.resources)),
                )
            }
            val crews = JSONObject()
            for (index in hospitalCrewUnlockLevels.indices) {
                val crew = next.crew(index)
                crews.put(
                    index.toString(),
                    JSONObject()
                        .put("enabled", JsonConfig.yesNo(crew.enabled))
                        .put("productId", crew.productId.ifBlank { "scalpel" })
                        .put("durationMs", crew.durationMs.coerceAtLeast(0L)),
                )
            }
            node.put("crews", crews)
            val fights = JSONObject()
                .put("damagePercent", normalizeHospitalDamage(next.fights.damagePercent))
                .put("boostShock", JsonConfig.yesNo(next.fights.boostShock))
                .put("boostMedicine", JsonConfig.yesNo(next.fights.boostMedicine))
            val bosses = JSONObject()
            for ((id, pick) in next.fights.bosses.toSortedMap()) {
                val invite = if (pick.invite == "all" || pick.invite == "clan") pick.invite else "none"
                bosses.put(
                    id.toString(),
                    JSONObject()
                        .put("enabled", JsonConfig.yesNo(pick.enabled))
                        .put("approach", if (pick.approach == "solo") "solo" else "invites")
                        .put("invite", invite)
                        .put("stop", normalizeStop(pick.stop)),
                )
            }
            fights.put("bosses", bosses)
            node.put("fights", fights)
            root.put("hospital", node)
        }
    }

    fun writeMutagens(enabled: Boolean, targets: Map<String, Int>) {
        updateJson { root ->
            val payload = JSONObject().put("enabled", JsonConfig.yesNo(enabled))
            val encoded = JSONObject()
            targets.forEach { (letter, level) -> encoded.put(letter, level) }
            payload.put("targets", encoded)
            root.put("mutagens", payload)
        }
    }

    fun writeWorkIds(ids: Collection<Int>) {
        updateJson { root ->
            val array = JSONArray()
            ids.forEach { array.put(it) }
            root.put("work_ids", array)
        }
    }

    fun writeGearPicks(weapons: Collection<Int>, pets: Collection<Int>) {
        updateJson { root ->
            val w = JSONArray()
            val p = JSONArray()
            weapons.forEach { w.put(it) }
            pets.forEach { p.put(it) }
            root.put("upgrade_weapons", w)
            root.put("upgrade_pets", p)
        }
    }

    fun writeUpgradeCurrency(kind: String, currency: String) {
        val key = if (kind == "weapon") "upgrade_weapon_currency" else "upgrade_pet_currency"
        updateJson { root -> root.put(key, currency) }
    }

    fun setBefriend(value: Boolean) {
        updateJson { root -> root.put("befriend", JsonConfig.yesNo(value)) }
    }

    private fun jsonNumber(value: Double): Number =
        if (value % 1.0 == 0.0) value.toInt() else value

    data class MutagenLoad(val enabled: Boolean, val targets: Map<String, Int>)

    fun parseMutagens(config: JSONObject?): MutagenLoad {
        val raw = config?.optJSONObject("mutagens")
        val enabled = raw?.let { JsonConfig.yesFlag(it.opt("enabled")) } ?: false
        val targets = linkedMapOf<String, Int>()
        val encoded = raw?.optJSONObject("targets")
        if (encoded != null) {
            for (letter in mutagenTypes) {
                if (!encoded.has(letter) || encoded.isNull(letter)) continue
                val level = when (val value = encoded.opt(letter)) {
                    is Int -> value
                    is Long -> value.toInt()
                    is Double -> value.toInt()
                    is String -> value.toIntOrNull()
                    else -> null
                }
                if (level != null && level in 2..20) targets[letter] = level
            }
        }
        return MutagenLoad(enabled, targets)
    }

    data class SideActivityLoad(
        val dice: DiceSettings,
        val poker: PokerSettings,
        val statUpgrades: StatUpgradeSettings,
        val pvp: PvpSettings,
    )

    fun parseSideActivities(config: JSONObject?): SideActivityLoad {
        val root = config ?: JSONObject()
        return SideActivityLoad(
            dice = JsonConfig.parseDiceSettings(root),
            poker = JsonConfig.parsePokerSettings(root),
            statUpgrades = JsonConfig.parseStatUpgrades(root),
            pvp = JsonConfig.parsePvpSettings(root),
        )
    }
}