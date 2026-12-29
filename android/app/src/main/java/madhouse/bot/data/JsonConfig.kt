package madhouse.bot.data

import madhouse.bot.event.EventFightSettings
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.nio.charset.StandardCharsets

object JsonConfig {
    fun readRoot(file: File): JSONObject =
        if (!file.isFile) JSONObject() else JSONObject(file.readText(StandardCharsets.UTF_8))

    fun parseEngineSettings(root: JSONObject): Settings {
        val bosses = mutableListOf<BossPick>()
        val rows = root.optJSONArray("bosses") ?: JSONArray()
        for (i in 0 until rows.length()) {
            val row = rows.optJSONObject(i) ?: continue
            val name = row.optString("name")
            if (name.isBlank()) continue
            bosses.add(
                BossPick(
                    name = name,
                    stop = normalizeStop(row.optString("stop", "unique_drops")),
                    approach = row.optString("approach", "invites"),
                    invite = row.optString("invite", "none"),
                ),
            )
        }
        val delay = root.optJSONArray("extra_delay_ms")
        val min = delay?.optLong(0) ?: 0L
        val max = delay?.optLong(1) ?: min
        val med = root.optJSONObject("medkits") ?: JSONObject()
        val mut = root.optJSONObject("mutagens") ?: JSONObject()
        val diceRaw = root.optJSONObject("dice") ?: JSONObject()
        val diceCombos = diceRaw.optString("priority_combos").split(",")
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .toSet()
        val statsRaw = root.optJSONObject("character_stats") ?: JSONObject()
        val pvpRaw = root.optJSONObject("pvp") ?: JSONObject()
        val targets = mutableMapOf<String, Int>()
        val rawTargets = mut.optJSONObject("targets")
        if (rawTargets != null) {
            val keys = rawTargets.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                jsonInt(rawTargets, key)?.let { targets[key] = it }
            }
        }
        return Settings(
            bosses = bosses,
            delayMin = min,
            delayMax = max,
            pollMs = ((root.optDouble("invite_poll_seconds", 3.0) * 1000).toLong()).coerceAtLeast(1000),
            inviteWaitMs = (root.optDouble("invite_wait_seconds", 10.0) * 1000).toLong(),
            acceptFrom = parseUsernames(root.opt("accept_from")),
            acceptFromInvite = yesFlag(root.opt("accept_from_invite")),
            useMedkits = yesFlag(med.opt("use"), default = true),
            buyMedkits = yesFlag(med.opt("buy"), default = true),
            buyQuantity = med.optInt("buy_quantity", 100),
            medkitType = med.optString("type", "heal_10").ifBlank { "heal_10" },
            medkitCurrency = normalizeMedkitCurrency(med.optString("buy_currency")),
            workIds = intList(root.optJSONArray("work_ids")),
            weapons = intList(root.optJSONArray("upgrade_weapons")),
            pets = intList(root.optJSONArray("upgrade_pets")),
            weaponCurrency = normalizeUpgradeCurrency(root.optString("upgrade_weapon_currency")),
            petCurrency = normalizeUpgradeCurrency(root.optString("upgrade_pet_currency")),
            mutagens = yesFlag(mut.opt("enabled")),
            mutagenTargets = targets,
            befriend = yesFlag(root.opt("befriend"), default = true),
            dice = parseDiceSettings(root),
            poker = parsePokerSettings(root),
            statUpgrades = parseStatUpgrades(root),
            pvp = parsePvpSettings(root),
            hospital = parseHospitalCraft(root),
        )
    }

    fun parseGlobalSettings(root: JSONObject): GlobalSettings {
        val medkits = root.optJSONObject("medkits")
        val wait = root.optDouble("invite_wait_seconds", 10.0)
        return GlobalSettings(
            inviteWaitSeconds = if (wait.isFinite() && wait >= 0) wait else 10.0,
            acceptFrom = parseUsernames(root.opt("accept_from")),
            acceptFromInvite = yesFlag(root.opt("accept_from_invite")),
            useMedkits = medkits?.let { yesFlag(it.opt("use"), default = true) } ?: true,
            buyMedkits = medkits?.let { yesFlag(it.opt("buy"), default = true) } ?: true,
            buyQuantity = (medkits?.optInt("buy_quantity", 100) ?: 100).coerceIn(1, 100),
            medkitType = when (medkits?.optString("type")) {
                "heal_full" -> "heal_full"
                else -> "heal_10"
            },
            medkitCurrency = normalizeMedkitCurrency(medkits?.optString("buy_currency")),
            befriend = yesFlag(root.opt("befriend"), default = true),
        )
    }

    fun parseDiceSettings(root: JSONObject): DiceSettings {
        val dice = root.optJSONObject("dice")
        val combos = dice?.optString("priority_combos").orEmpty()
            .split(",")
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .toSet()
        return DiceSettings(
            enabled = yesFlag(dice?.opt("enabled")),
            freePlay = yesFlag(dice?.opt("free"), default = true),
            paidPlay = yesFlag(dice?.opt("paid")),
            paidCount = dice?.optInt("paid_count", 0)?.coerceAtLeast(0) ?: 0,
            priorityCombos = combos.ifEmpty { defaultDiceCombos.toSet() },
        )
    }

    fun parsePokerSettings(root: JSONObject): PokerSettings {
        val poker = root.optJSONObject("poker")
        val combos = poker?.optString("priority_combos").orEmpty()
            .split(",")
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .toSet()
        return PokerSettings(
            enabled = yesFlag(poker?.opt("enabled")),
            paidCount = poker?.optInt("paid_count", 0)?.coerceAtLeast(0) ?: 0,
            priorityCombos = combos.ifEmpty { defaultPokerCombos.toSet() },
        )
    }

    fun parseStatUpgrades(root: JSONObject): StatUpgradeSettings {
        val stats = root.optJSONObject("character_stats")
        return StatUpgradeSettings(
            madness = yesFlag(stats?.opt("madness"), default = true),
            aggression = yesFlag(stats?.opt("aggression"), default = true),
            rage = yesFlag(stats?.opt("rage")),
        )
    }

    fun parseHospitalCraft(root: JSONObject?): HospitalCraftSettings {
        val node = root?.optJSONObject("hospital") ?: return HospitalCraftSettings()
        val picks = hospitalCraftProducts.associate { spec ->
            val row = node.optJSONObject(spec.id)
            spec.id to HospitalCraftPick(
                enabled = yesFlag(row?.opt("enabled")),
                amount = (row?.optInt("amount", 0) ?: 0).coerceAtLeast(0),
                resources = yesFlag(row?.opt("resources")),
            )
        }
        val crewsNode = node.optJSONObject("crews")
        val crews = hospitalCrewUnlockLevels.indices.associate { index ->
            val row = crewsNode?.optJSONObject(index.toString())
            index to HospitalCrewPick(
                enabled = yesFlag(row?.opt("enabled")),
                productId = row?.optString("productId").orEmpty().ifBlank { "scalpel" },
                durationMs = row?.optLong("durationMs", 0L)?.coerceAtLeast(0L) ?: 0L,
            )
        }
        return HospitalCraftSettings(picks, crews, parseHospitalFights(node.optJSONObject("fights")))
    }

    fun parseHospitalFights(node: JSONObject?): HospitalFightSettings {
        val damage = normalizeHospitalDamage(node?.optInt("damagePercent", 3) ?: 3)
        val legacyBoost = yesFlag(node?.opt("boost"))
        val boostShock = if (node?.has("boostShock") == true) yesFlag(node.opt("boostShock")) else legacyBoost
        val boostMedicine = if (node?.has("boostMedicine") == true) yesFlag(node.opt("boostMedicine")) else legacyBoost
        val bossesNode = node?.optJSONObject("bosses")
        val bosses = mutableMapOf<Int, HospitalBossPick>()
        if (bossesNode != null) {
            val keys = bossesNode.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                val id = key.toIntOrNull() ?: continue
                val row = bossesNode.optJSONObject(key) ?: continue
                val invite = row.optString("invite", "none")
                bosses[id] = HospitalBossPick(
                    enabled = yesFlag(row.opt("enabled")),
                    approach = if (row.optString("approach") == "solo") "solo" else "invites",
                    invite = if (invite == "all" || invite == "clan") invite else "none",
                    stop = normalizeStop(row.optString("stop", "unique_drops")),
                )
            }
        }
        return HospitalFightSettings(damage, boostShock, boostMedicine, bosses)
    }

    fun parseEventSettings(root: JSONObject?): EventFightSettings {
        val node = root?.optJSONObject("event")
        val currency = node?.optString("gift_currency").orEmpty().trim()
        return EventFightSettings(
            enabled = yesFlag(node?.opt("enabled")),
            giftSpinEnabled = yesFlag(node?.opt("gift_spin_enabled")),
            giftCurrency = if (currency == "dollar") "dollar" else "flakes",
        )
    }

    fun parsePvpSettings(root: JSONObject): PvpSettings {
        val pvp = root.optJSONObject("pvp")
        return PvpSettings(
            enabled = yesFlag(pvp?.opt("enabled")),
            buyEnergyPills = yesFlag(pvp?.opt("buy_energy_pills"), default = true),
            buyMedkits = yesFlag(pvp?.opt("buy_medkits"), default = true),
            maxRefreshes = pvp?.optInt("max_refreshes", 5)?.coerceAtLeast(0) ?: 5,
        )
    }

    fun yesFlag(value: Any?, default: Boolean = false): Boolean = when (value) {
        is Boolean -> value
        is String -> {
            val v = value.trim()
            v.equals("yes", ignoreCase = true) || v.equals("true", ignoreCase = true)
        }
        else -> default
    }

    fun yesNo(value: Boolean): String = if (value) "yes" else "no"

    fun intList(array: JSONArray?): List<Int> {
        if (array == null) return emptyList()
        return (0 until array.length()).mapNotNull { array.optInt(it).takeIf { id -> id > 0 } }
    }

    private fun jsonInt(obj: JSONObject, key: String): Int? {
        if (!obj.has(key) || obj.isNull(key)) return null
        return when (val raw = obj.opt(key)) {
            is Int -> raw
            is Long -> raw.toInt()
            is Double -> raw.toInt()
            is String -> raw.toIntOrNull()
            else -> null
        }
    }
}