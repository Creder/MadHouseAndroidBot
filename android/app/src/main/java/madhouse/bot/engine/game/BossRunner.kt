package madhouse.bot.engine.game

import android.content.Context
import madhouse.bot.data.DiceSettings
import madhouse.bot.data.PvpSettings
import madhouse.bot.data.StatUpgradeSettings
import madhouse.bot.data.normalizeUpgradeCurrency
import madhouse.bot.engine.BotEngine
import madhouse.bot.engine.EngineBridge
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.time.LocalDate

class BossRunner(private val context: Context) {
    @Volatile var stop = false
    private val stopped = { stop }

    fun run(token: String) {
        val files = context.filesDir
        val db = DropDb(File(files, "boss_drops.json"))
        val api = GameApi(token, { renew() }, stopped)
        val hub = BattleHub(api, stopped)
        val medkits = Medkits()
        val damage = mutableMapOf<Int, Int>()
        EngineBridge.clearSessionDrops()
        EngineBridge.postRunning(true)
        logMain("Запуск движка…")
        var playerId = 0
        var booted = false
        var cursor = 0
        var current: Pair<String, Int>? = null
        var announced: Int? = null
        var waitFrom = 0L
        var priority = false
        var statRunDay: LocalDate? = null
        var diceRunDay: LocalDate? = null
        var pvpEnergyRefillDay: LocalDate? = null
        val progressFile = File(files, "stat_progress.json")
        try {
            while (!stop) {
                try {
                if (!booted) {
                    val me = api.obj("GET", "/api/me")
                    PlayerBoard.publish(readPlayer(me))
                    playerId = me.n("playerId") ?: throw RuntimeException("нет playerId")
                    logMain("Игрок ${me.optString("nickname").ifBlank { me.optString("username") }} #$playerId")
                    pullStatistics(api, db)
                    booted = true
                }
                val settings = readSettings()
                ensureDailyCharacterStats(
                    api,
                    settings.statUpgrades,
                    progressFile,
                    stopped,
                    dayTracker = { statRunDay },
                    onDayTracked = { statRunDay = it },
                )
                ensureDailyDice(
                    api,
                    settings.dice,
                    File(files, "boss_clicker.json"),
                    settings.delayMin,
                    settings.delayMax,
                    stopped,
                    dayTracker = { diceRunDay },
                    onDayTracked = { diceRunDay = it },
                )
                ensureDailyPvpEnergyRefill(
                    api,
                    settings.pvp,
                    File(files, "pvp_energy_refills.json"),
                    stopped,
                    dayTracker = { pvpEnergyRefillDay },
                    onDayTracked = { pvpEnergyRefillDay = it },
                )
                val order = enabled(db, settings)
                if (order.isEmpty()) {
                    logMain("Никого в очереди. В карточке босса включи «В очереди» и Сохранить.")
                    sleepMs(settings.pollMs, stopped)
                    continue
                }
                if (current == null) {
                    if (settings.weapons.isNotEmpty() || settings.pets.isNotEmpty()) {
                        runGear(
                            api,
                            settings.weapons,
                            settings.pets,
                            settings.weaponCurrency,
                            settings.petCurrency,
                            File(files, "gear.json"),
                            stopped,
                        )
                    }
                    if (settings.mutagens) runMutagens(api, settings.mutagenTargets, stopped)
                    val priorityHit = takePriority(api, db, settings)
                    if (priorityHit != null) {
                        current = priorityHit
                        priority = true
                    }
                }
                if (current == null) {
                    val open = order.filter { db.stopReason(it.second, it.third.stop) == null }
                    if (open.isEmpty()) {
                        logMain("Все выбранные боссы закрыты")
                        sleepMs(settings.pollMs, stopped)
                        continue
                    }
                    val pick = open[cursor % open.size]
                    val bossId = pick.second
                    val flags = pick.third
                    if (flags.approach == "invites") {
                        if (announced != bossId) {
                            val card = api.obj("GET", "/api/bosses/$bossId")
                            db.syncFromCard(card)
                            val reason = db.stopReason(bossId, flags.stop)
                            if (reason != null) {
                                logMain("Пропуск ${db.name(bossId)}: $reason")
                                cursor += 1
                                announced = null
                                continue
                            }
                            logBattle("Жду приглашение на босса ${db.name(bossId)}")
                            announced = bossId
                            waitFrom = System.currentTimeMillis()
                        }
                        val invite = inviteFor(api, bossId)
                        if (invite == null) {
                            val waited = System.currentTimeMillis() - waitFrom
                            if (waited >= settings.inviteWaitMs && open.size > 1) {
                                logBattle("нет приглашения на босса ${db.name(bossId)}, дальше по очереди")
                                cursor += 1
                                announced = null
                                continue
                            }
                            sleepMs(settings.pollMs, stopped)
                            continue
                        }
                        if (!repairIfBroken(api, stopped)) {
                            sleepMs(settings.pollMs, stopped)
                            continue
                        }
                        val accepted = api.obj(
                            "POST",
                            "/api/bosses/invitations/${invite.optString("invitationId")}/accept",
                            JSONObject().put("operationId", op()),
                        )
                        if (accepted.opt("success") == false) {
                            logBattle("не принял: ${accepted.optString("error")}")
                            sleepMs(settings.pollMs, stopped)
                            continue
                        }
                        val battleId = accepted.obj("invitation")?.optString("battleId").orEmpty()
                            .ifBlank { invite.optString("battleId") }
                        if (battleId.isBlank()) continue
                        current = battleId to bossId
                    } else {
                        announced = null
                        val card = api.obj("GET", "/api/bosses/$bossId")
                        db.syncFromCard(card)
                        val reason = db.stopReason(bossId, flags.stop)
                        if (reason != null) {
                            logMain("Пропуск ${db.name(bossId)}: $reason")
                            cursor += 1
                            continue
                        }
                        val active = card.obj("activeBattle")
                        if (active != null && active.optString("status") == "active" && inThis(active, playerId)) {
                            current = active.optString("battleId") to bossId
                            logBattle("Уже в бою с боссом ${db.name(bossId)}")
                        } else if (card.obj("state")?.opt("canStartFight") == false) {
                            logBattle("Бой с ${db.name(bossId)} сейчас начать нельзя, жду")
                            sleepMs(settings.pollMs, stopped)
                            continue
                        } else {
                            if (!repairIfBroken(api, stopped)) {
                                sleepMs(settings.pollMs, stopped)
                                continue
                            }
                            logBattle("Начинаю бой с боссом ${db.name(bossId)}")
                            val started = api.obj(
                                "POST",
                                "/api/bosses/$bossId/battles",
                                JSONObject().put("operationId", op("boss-start")),
                            )
                            if (started.opt("success") == false) {
                                logBattle("не начал бой: ${started.optString("error")}")
                                sleepMs(settings.pollMs, stopped)
                                continue
                            }
                            val battle = started.obj("battle")
                            val battleId = battle?.optString("battleId").orEmpty()
                            if (battleId.isBlank()) {
                                logBattle("сервер не вернул бой")
                                continue
                            }
                            current = battleId to bossId
                        }
                    }
                }
                val (battleId, bossId) = current ?: continue
                val flags = order.firstOrNull { it.second == bossId }?.third
                val invite = if (priority) {
                    if (settings.acceptFromInvite) "all" else "none"
                } else {
                    flags?.invite ?: "none"
                }
                val settingsNow = readSettings()
                val outcome = fight(
                    api, db, hub, battleId, bossId, playerId, invite,
                    settingsNow.delayMin, settingsNow.delayMax, medkits, damage, ::readSettings, stopped,
                )
                logBattle(outcome)
                pullBoss(api, db, bossId)
                pullStatistics(api, db)
                if (settingsNow.befriend) {
                    befriendAfterFight(
                        api, battleId, playerId, settingsNow.delayMin, settingsNow.delayMax, stopped,
                    )
                }
                if (settingsNow.workIds.isNotEmpty()) {
                    runWorks(
                        api, settingsNow.workIds, settingsNow.delayMin, settingsNow.delayMax,
                        File(files, "works.json"), stopped,
                    )
                }
                if (settingsNow.pvp.enabled) {
                    runPvpAfterBoss(api, settingsNow.pvp, File(files, "pvp_energy_refills.json"), stopped)
                }
                current = null
                announced = null
                priority = false
                cursor += 1
                } catch (_: Stopped) {
                    break
                } catch (error: ApiError) {
                    if (error.status == 401) {
                        logMain("Ключ отклонён ($error). Остановлен")
                        break
                    }
                    logMain("ошибка API: $error. Перезапускаю цикл")
                    pauseAfterFault()
                } catch (error: Exception) {
                    logMain("ошибка: ${error.message ?: error.javaClass.simpleName}. Перезапускаю цикл")
                    pauseAfterFault()
                }
            }
        } catch (_: Stopped) {
            logMain("Остановлен")
        } finally {
            hub.close()
            BattleBoard.clear()
            EngineBridge.postRunning(false)
            logMain("Цикл боссов завершён")
        }
    }

    private fun pauseAfterFault() {
        val wait = try {
            readSettings().pollMs
        } catch (_: Exception) {
            3000L
        }
        sleepMs(wait, stopped)
    }

    private fun pullBoss(api: GameApi, db: DropDb, bossId: Int) {
        try {
            db.syncFromCard(api.obj("GET", "/api/bosses/$bossId"))
        } catch (error: Exception) {
            logMain("Карточку босса не обновил: ${error.message ?: error.javaClass.simpleName}")
        }
    }

    private fun pullStatistics(api: GameApi, db: DropDb) {
        try {
            if (db.syncStatistics(api)) logMain("Статистика убийств обновлена с сервера")
        } catch (error: Exception) {
            logMain("Статистику с сервера не прочитал: ${error.message ?: error.javaClass.simpleName}")
        }
    }

    private fun renew(): String = BotEngine.renewToken(context)

    private fun readSettings(): Settings {
        val file = File(context.filesDir, "boss_clicker.json")
        val root = if (file.isFile) JSONObject(file.readText()) else JSONObject()
        val bosses = mutableListOf<BossPick>()
        val rows = root.optJSONArray("bosses") ?: JSONArray()
        for (i in 0 until rows.length()) {
            val row = rows.optJSONObject(i) ?: continue
            val name = row.optString("name")
            if (name.isBlank()) continue
            bosses.add(
                BossPick(
                    name = name,
                    stop = row.optString("stop", "never"),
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
                rawTargets.n(key)?.let { targets[key] = it }
            }
        }
        return Settings(
            bosses = bosses,
            delayMin = min,
            delayMax = max,
            pollMs = ((root.optDouble("invite_poll_seconds", 3.0) * 1000).toLong()).coerceAtLeast(1000),
            inviteWaitMs = (root.optDouble("invite_wait_seconds", 10.0) * 1000).toLong(),
            acceptFrom = root.optString("accept_from").split(',').map { it.trim() }.filter { it.isNotEmpty() },
            acceptFromInvite = yes(root.optString("accept_from_invite")),
            useMedkits = yes(med.optString("use", "yes")),
            buyMedkits = yes(med.optString("buy", "yes")),
            buyQuantity = med.optInt("buy_quantity", 100),
            preventDeath = yes(med.optString("prevent_death", "yes")),
            medkitType = med.optString("type", "heal_10").ifBlank { "heal_10" },
            workIds = ints(root.optJSONArray("work_ids")),
            weapons = ints(root.optJSONArray("upgrade_weapons")),
            pets = ints(root.optJSONArray("upgrade_pets")),
            weaponCurrency = normalizeUpgradeCurrency(root.optString("upgrade_weapon_currency")),
            petCurrency = normalizeUpgradeCurrency(root.optString("upgrade_pet_currency")),
            mutagens = yes(mut.optString("enabled")),
            mutagenTargets = targets,
            befriend = yes(root.optString("befriend", "yes")),
            dice = DiceSettings(
                enabled = yes(diceRaw.optString("enabled")),
                freePlay = yes(diceRaw.optString("free", "yes")),
                paidPlay = yes(diceRaw.optString("paid")),
                paidCount = diceRaw.optInt("paid_count", 0).coerceAtLeast(0),
                priorityCombos = diceCombos.ifEmpty { madhouse.bot.data.defaultDiceCombos.toSet() },
            ),
            statUpgrades = StatUpgradeSettings(
                madness = yes(statsRaw.optString("madness", "yes")),
                aggression = yes(statsRaw.optString("aggression", "yes")),
                rage = yes(statsRaw.optString("rage")),
            ),
            pvp = PvpSettings(
                enabled = yes(pvpRaw.optString("enabled")),
                buyEnergyPills = yes(pvpRaw.optString("buy_energy_pills", "yes")),
                buyMedkits = yes(pvpRaw.optString("buy_medkits", "yes")),
                maxRefreshes = pvpRaw.optInt("max_refreshes", 5).coerceAtLeast(0),
            ),
        )
    }

    private fun enabled(db: DropDb, settings: Settings): List<Triple<String, Int, BossPick>> {
        val rows = db.root.optJSONArray("bosses") ?: JSONArray()
        val byName = mutableMapOf<String, Int>()
        for (i in 0 until rows.length()) {
            val row = rows.optJSONObject(i) ?: continue
            byName.putIfAbsent(row.optString("name").trim().lowercase(), row.optInt("id"))
        }
        return settings.bosses.mapNotNull { pick ->
            val id = byName[pick.name.trim().lowercase()] ?: return@mapNotNull null
            Triple(pick.name, id, pick)
        }
    }

    private fun takePriority(api: GameApi, db: DropDb, settings: Settings): Pair<String, Int>? {
        val wanted = settings.acceptFrom.map { it.lowercase() }.toSet()
        if (wanted.isEmpty()) return null
        val payload = api.obj("GET", "/api/bosses/invitations", query = "direction=incoming&status=pending")
        val items = payload.optJSONArray("items") ?: return null
        for (i in 0 until items.length()) {
            val invite = items.optJSONObject(i) ?: continue
            val peer = invite.optString("peerUsername").lowercase()
            if (peer !in wanted) continue
            val bossId = invite.n("bossId") ?: continue
            if (!repairIfBroken(api, stopped)) return null
            val accepted = api.obj(
                "POST",
                "/api/bosses/invitations/${invite.optString("invitationId")}/accept",
                JSONObject().put("operationId", op()),
            )
            if (accepted.opt("success") == false) return null
            val battleId = accepted.obj("invitation")?.optString("battleId").orEmpty().ifBlank { invite.optString("battleId") }
            if (battleId.isBlank()) return null
            logBattle("Приоритет: принимаю приглашение на босса ${db.name(bossId)} от $peer")
            return battleId to bossId
        }
        return null
    }

    private fun inviteFor(api: GameApi, bossId: Int): JSONObject? {
        val payload = api.obj("GET", "/api/bosses/invitations", query = "direction=incoming&status=pending")
        val items = payload.optJSONArray("items") ?: return null
        for (i in 0 until items.length()) {
            val invite = items.optJSONObject(i) ?: continue
            if (invite.n("bossId") == bossId) return invite
        }
        return null
    }

    private fun inThis(battle: JSONObject, playerId: Int): Boolean {
        val people = battle.optJSONArray("participants") ?: return false
        for (i in 0 until people.length()) {
            if (people.optJSONObject(i)?.optInt("playerId") == playerId) return true
        }
        return false
    }

    private fun ints(array: JSONArray?): List<Int> {
        if (array == null) return emptyList()
        return (0 until array.length()).mapNotNull { array.optInt(it).takeIf { id -> id > 0 } }
    }

    private fun yes(value: String?): Boolean = value.equals("yes", true) || value.equals("true", true)
}
