package madhouse.bot.engine.loop

import android.content.Context
import madhouse.bot.data.BossPick
import madhouse.bot.data.BotConfig
import madhouse.bot.data.JsonFiles
import madhouse.bot.data.Settings
import madhouse.bot.engine.BotEngine
import madhouse.bot.engine.EngineRuntime
import madhouse.bot.engine.domain.DropDb
import madhouse.bot.engine.domain.Medkits
import madhouse.bot.engine.domain.befriendAfterFight
import madhouse.bot.engine.domain.ensureDailyCharacterStats
import madhouse.bot.engine.domain.PaidAttemptGate
import madhouse.bot.engine.domain.ensureDailyDice
import madhouse.bot.engine.domain.ensurePoker
import madhouse.bot.engine.domain.ensureDailyPvpEnergyRefill
import madhouse.bot.engine.domain.fight
import madhouse.bot.engine.domain.alertBotHalted
import madhouse.bot.engine.domain.alertQueueEmpty
import madhouse.bot.engine.domain.logBattle
import madhouse.bot.engine.domain.logMain
import madhouse.bot.engine.domain.setEngineActivity
import madhouse.bot.engine.domain.readPlayer
import madhouse.bot.engine.domain.chestPollDelay
import madhouse.bot.engine.domain.logMutagen
import madhouse.bot.engine.domain.logWork
import madhouse.bot.engine.domain.repairIfBroken
import madhouse.bot.engine.domain.runGear
import madhouse.bot.engine.domain.runMutagenChests
import madhouse.bot.engine.domain.runMutagens
import madhouse.bot.engine.domain.logHospital
import madhouse.bot.engine.domain.runHospitalCraft
import madhouse.bot.engine.domain.runWorks
import madhouse.bot.engine.domain.extraDelay
import madhouse.bot.engine.domain.runPvpAfterBoss
import madhouse.bot.engine.domain.sleepMs
import madhouse.bot.engine.network.ApiError
import madhouse.bot.engine.network.GameApi
import madhouse.bot.engine.network.Stopped
import madhouse.bot.engine.network.n
import madhouse.bot.engine.network.obj
import madhouse.bot.engine.network.op
import madhouse.bot.engine.realtime.BattleHub
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.time.LocalDate

class BossRunner(private val context: Context) {
    @Volatile
    var stop = false
    private val stopped = { stop }
    private val skippedInvites = mutableSetOf<String>()
    private var settingsCache: Settings? = null
    private var settingsStamp = 0L
    private var settingsSize = -1L

    private data class ActiveFight(
        val battleId: String,
        val bossId: Int,
        val seed: JSONObject? = null,
    )

    fun run(token: String) {
        val files = context.filesDir
        val db = DropDb(File(files, "boss_drops.json"))
        val api = GameApi(token, { renew() }, stopped)
        val hub = BattleHub(api, stopped)
        val medkits = Medkits()
        EngineRuntime.bridge.postRunning(true)
        logMain("Запуск движка…")
        var playerId = 0
        var booted = false
        var cursor = 0
        var current: ActiveFight? = null
        var announced: Int? = null
        var waitFrom = 0L
        var priority = false
        var statRunDay: LocalDate? = null
        var diceRunDay: LocalDate? = null
        val dicePaidGate = PaidAttemptGate()
        val pokerPaidGate = PaidAttemptGate()
        var pvpEnergyRefillDay: LocalDate? = null
        var battleResumeChecked = false
        var queueIdleAlerted = false
        val progressFile = File(files, "stat_progress.json")
        val worksFile = File(files, "works.json")
        var nextWorksAt = 0L
        var nextChestsAt = 0L
        var nextCraftAt = 0L
        var nextHospitalAt = 0L
        try {
            while (!stop) {
                try {
                    if (!booted) {
                        val me = api.obj("GET", "/api/me")
                        EngineRuntime.player.publish(readPlayer(me))
                        playerId = me.n("playerId") ?: throw RuntimeException("нет playerId")
                        logMain(
                            "Игрок ${
                                me.optString("nickname").ifBlank { me.optString("username") }
                            } #$playerId"
                        )
                        pullStatistics(api, db)
                        try {
                            db.syncStash(api)
                        } catch (error: Exception) {
                            logMain("Заначки не обновил: ${error.message ?: error.javaClass.simpleName}")
                        }
                        booted = true
                    }
                    val settings = loadSettings()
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
                        File(files, BotConfig.FILE_NAME),
                        settings.delayMin,
                        settings.delayMax,
                        stopped,
                        dayTracker = { diceRunDay },
                        onDayTracked = { diceRunDay = it },
                        paidGate = dicePaidGate,
                    )
                    ensurePoker(
                        api,
                        settings.poker,
                        File(files, BotConfig.FILE_NAME),
                        settings.delayMin,
                        settings.delayMax,
                        stopped,
                        pokerPaidGate,
                    )
                    ensureDailyPvpEnergyRefill(
                        api,
                        settings.pvp,
                        stopped,
                        dayTracker = { pvpEnergyRefillDay },
                        onDayTracked = { pvpEnergyRefillDay = it },
                    )
                    val order = enabled(db, settings)
                    if (current == null && !battleResumeChecked && order.isNotEmpty()) {
                        battleResumeChecked = true
                        resumeOngoingBattle(api, db, order, playerId, stopped)?.let { current = it }
                    }
                    if (current == null) {
                        val due = runBetweenBattles(
                            api,
                            settings,
                            worksFile,
                            nextWorksAt,
                            nextChestsAt,
                            nextCraftAt,
                            nextHospitalAt,
                        )
                        nextWorksAt = due.worksAt
                        nextChestsAt = due.chestsAt
                        nextCraftAt = due.craftAt
                        nextHospitalAt = due.hospitalAt
                    }
                    if (order.isEmpty() && current == null) {
                        setEngineActivity("Очередь пуста")
                        logMain("Никого в очереди. В карточке босса включи «В очереди» и Сохранить.")
                        if (!queueIdleAlerted) {
                            queueIdleAlerted = true
                            alertQueueEmpty("Никого в очереди. В карточке босса включи «В очереди» и Сохранить.")
                        }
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
                        val priorityHit = takePriority(api, db, settings)
                        if (priorityHit != null) {
                            current = priorityHit
                            priority = true
                        }
                    }
                    if (current == null) {
                        val open = order.filter { pick ->
                            val reason = db.stopReason(pick.second, pick.third.stop)
                            if (reason == null) true else {
                                leaveQueue(pick.first, reason)
                                false
                            }
                        }
                        if (open.isEmpty()) {
                            setEngineActivity("Очередь пуста")
                            logMain("Все выбранные боссы закрыты")
                            if (!queueIdleAlerted) {
                                queueIdleAlerted = true
                                alertQueueEmpty("Все выбранные боссы закрыты")
                            }
                            sleepMs(settings.pollMs, stopped)
                            continue
                        }
                        queueIdleAlerted = false
                        val pick = open[cursor % open.size]
                        val bossId = pick.second
                        val flags = pick.third
                        if (flags.approach == "invites") {
                            if (announced != bossId) {
                                val card = api.obj("GET", "/api/bosses/$bossId")
                                db.syncFromCard(card)
                                val reason = db.stopReason(bossId, flags.stop)
                                if (reason != null) {
                                    leaveQueue(pick.first, reason)
                                    cursor += 1
                                    announced = null
                                    continue
                                }
                                logBattle("Жду приглашение на босса ${db.name(bossId)}")
                                setEngineActivity("Жду приглашение · ${db.name(bossId)}")
                                announced = bossId
                                waitFrom = System.currentTimeMillis()
                            }
                            val invite = inviteFor(api, bossId)
                            if (invite == null) {
                                setEngineActivity("Жду приглашение · ${db.name(bossId)}")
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
                            val inviteId = invite.optString("invitationId")
                            val accepted = try {
                                api.obj(
                                    "POST",
                                    "/api/bosses/invitations/$inviteId/accept",
                                    JSONObject().put("operationId", op()),
                                )
                            } catch (error: ApiError) {
                                if (isRoomFull(error)) {
                                    skipFullRoom(inviteId, db.name(bossId), open.size > 1)
                                    if (open.size > 1) {
                                        cursor += 1
                                        announced = null
                                    } else {
                                        sleepMs(settings.pollMs, stopped)
                                    }
                                    continue
                                }
                                throw error
                            }
                            if (accepted.opt("success") == false) {
                                val err = accepted.optString("error")
                                if (isRoomFullError(err)) {
                                    skipFullRoom(inviteId, db.name(bossId), open.size > 1)
                                    if (open.size > 1) {
                                        cursor += 1
                                        announced = null
                                    } else {
                                        sleepMs(settings.pollMs, stopped)
                                    }
                                    continue
                                }
                                logBattle("не принял: $err")
                                sleepMs(settings.pollMs, stopped)
                                continue
                            }
                            val battleId =
                                accepted.obj("invitation")?.optString("battleId").orEmpty()
                                    .ifBlank { invite.optString("battleId") }
                            if (battleId.isBlank()) continue
                            current = ActiveFight(battleId, bossId, seedFromAccept(accepted, invite))
                        } else {
                            announced = null
                            val card = api.obj("GET", "/api/bosses/$bossId")
                            db.syncFromCard(card)
                            val reason = db.stopReason(bossId, flags.stop)
                            if (reason != null) {
                                leaveQueue(pick.first, reason)
                                cursor += 1
                                continue
                            }
                            val active = card.obj("activeBattle")
                            if (active != null && active.optString("status") == "active" && inThis(
                                    active,
                                    playerId
                                )
                            ) {
                                current = ActiveFight(active.optString("battleId"), bossId, active)
                                logBattle("Уже в бою с боссом ${db.name(bossId)}")
                                setEngineActivity("Бой · ${db.name(bossId)}")
                            } else if (card.obj("state")?.opt("canStartFight") == false) {
                                logBattle("Бой с ${db.name(bossId)} сейчас начать нельзя, жду")
                                setEngineActivity("Жду · ${db.name(bossId)}")
                                sleepMs(settings.pollMs, stopped)
                                continue
                            } else {
                                if (!repairIfBroken(api, stopped)) {
                                    sleepMs(settings.pollMs, stopped)
                                    continue
                                }
                                logBattle("Начинаю бой с боссом ${db.name(bossId)}")
                                setEngineActivity("Бой · ${db.name(bossId)}")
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
                                current = ActiveFight(battleId, bossId, battle)
                            }
                        }
                    }
                    val fightNow = current ?: continue
                    val battleId = fightNow.battleId
                    val bossId = fightNow.bossId
                    val flags = order.firstOrNull { it.second == bossId }?.third
                    val invite = if (priority) {
                        if (settings.acceptFromInvite) "all" else "none"
                    } else {
                        flags?.invite ?: "none"
                    }
                    val settingsNow = loadSettings()
                    val outcome = fight(
                        api,
                        db,
                        hub,
                        battleId,
                        bossId,
                        playerId,
                        invite,
                        settingsNow.delayMin,
                        settingsNow.delayMax,
                        medkits,
                        ::loadSettings,
                        stopped,
                        fightNow.seed,
                    )
                    logBattle(outcome)
                    pullBoss(api, db, bossId)
                    if (flags != null) {
                        val reason = db.stopReason(bossId, flags.stop)
                        if (reason != null) leaveQueue(flags.name, reason)
                    }
                    pullStatistics(api, db)
                    if (settingsNow.befriend) {
                        befriendAfterFight(
                            api,
                            battleId,
                            playerId,
                            settingsNow.delayMin,
                            settingsNow.delayMax,
                            stopped,
                        )
                    }
                    if (settingsNow.pvp.enabled) {
                        runPvpAfterBoss(
                            api,
                            settingsNow.pvp,
                            stopped,
                            settingsNow.medkitCurrency,
                        )
                    }
                    current = null
                    announced = null
                    priority = false
                    cursor += 1
                    setEngineActivity("Жду")
                } catch (_: Stopped) {
                    break
                } catch (error: ApiError) {
                    if (error.status == 401) {
                        logMain("Ключ отклонён ($error). Остановлен")
                        alertBotHalted("Ключ отклонён")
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
            if (!stop) alertBotHalted("Цикл боссов завершён")
            EngineRuntime.onEngineStopped()
            logMain("Цикл боссов завершён")
        }
    }

    /**
     * Работы, ящики и крафт только когда боя нет, тем же клиентом, что и удары.
     * Пока ждём приглашение, повтор ограничен теми же паузами, что раньше были у отдельных циклов.
     */
    private fun runBetweenBattles(
        api: GameApi,
        settings: Settings,
        worksFile: File,
        worksAt: Long,
        chestsAt: Long,
        craftAt: Long,
        hospitalAt: Long,
    ): SideDue {
        var nextWorks = worksAt
        var nextChests = chestsAt
        var nextCraft = craftAt
        var nextHospital = hospitalAt
        val now = System.currentTimeMillis()
        if (now >= nextChests) {
            try {
                runMutagenChests(api, stopped)
            } catch (error: Stopped) {
                throw error
            } catch (error: Exception) {
                logMutagen("Ящики: ${error.message ?: error.javaClass.simpleName}")
            }
            nextChests = System.currentTimeMillis() + chestPollDelay()
        }
        if (settings.workIds.isNotEmpty() && now >= nextWorks) {
            try {
                runWorks(
                    api,
                    settings.workIds,
                    settings.delayMin,
                    settings.delayMax,
                    worksFile,
                    stopped,
                )
            } catch (error: Stopped) {
                throw error
            } catch (error: Exception) {
                logWork("ошибка: ${error.message ?: error.javaClass.simpleName}")
            }
            nextWorks = System.currentTimeMillis() + 60_000
        }
        if (settings.mutagens && settings.mutagenTargets.isNotEmpty() && now >= nextCraft) {
            val crafted = try {
                runMutagens(api, settings.mutagenTargets, stopped)
            } catch (error: Stopped) {
                throw error
            } catch (error: Exception) {
                logMutagen("ошибка: ${error.message ?: error.javaClass.simpleName}")
                false
            }
            if (!crafted) {
                nextCraft = System.currentTimeMillis() + 60_000
            } else if (settings.delayMax > 0) {
                extraDelay(settings.delayMin, settings.delayMax, stopped)
                nextCraft = System.currentTimeMillis()
            } else {
                nextCraft = System.currentTimeMillis() + 3_000
            }
        }
        if (settings.hospital.anyEnabled() && now >= nextHospital) {
            try {
                runHospitalCraft(api, settings.hospital, stopped)
            } catch (error: Stopped) {
                throw error
            } catch (error: Exception) {
                logHospital("ошибка: ${error.message ?: error.javaClass.simpleName}")
            }
            nextHospital = System.currentTimeMillis() + 20_000
        }
        return SideDue(nextWorks, nextChests, nextCraft, nextHospital)
    }

    private fun pauseAfterFault() {
        val wait = try {
            loadSettings().pollMs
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

    private fun loadSettings(): Settings {
        val file = File(context.filesDir, BotConfig.FILE_NAME)
        val stamp = file.lastModified()
        val size = if (file.isFile) file.length() else -1L
        val cached = settingsCache
        if (cached != null && stamp == settingsStamp && size == settingsSize) return cached
        val next = BotConfig.loadOrEmpty(context.filesDir).engineSettings()
        settingsCache = next
        settingsStamp = stamp
        settingsSize = size
        return next
    }

    private fun leaveQueue(name: String, reason: String) {
        val file = File(context.filesDir, BotConfig.FILE_NAME)
        val root = try {
            if (!file.isFile) return
            JSONObject(file.readText(Charsets.UTF_8))
        } catch (_: Exception) {
            return
        }
        val bosses = root.optJSONArray("bosses") ?: return
        val next = JSONArray()
        val key = name.trim().lowercase()
        var removed = false
        for (index in 0 until bosses.length()) {
            val row = bosses.optJSONObject(index) ?: continue
            if (row.optString("name").trim().lowercase() == key) {
                removed = true
                continue
            }
            next.put(row)
        }
        if (!removed) return
        root.put("bosses", next)
        JsonFiles.writeJson(file, root)
        logMain("Убрал из очереди $name: $reason")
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

    private fun takePriority(api: GameApi, db: DropDb, settings: Settings): ActiveFight? {
        val wanted = settings.acceptFrom.map { it.lowercase() }.toSet()
        if (wanted.isEmpty()) return null
        val items = pendingInvites(api) ?: return null
        for (i in 0 until items.length()) {
            val invite = items.optJSONObject(i) ?: continue
            val peer = invite.optString("peerUsername").lowercase()
            if (peer !in wanted) continue
            val bossId = invite.n("bossId") ?: continue
            val inviteId = invite.optString("invitationId")
            if (inviteId.isNotBlank() && inviteId in skippedInvites) continue
            if (!repairIfBroken(api, stopped)) return null
            val accepted = try {
                api.obj(
                    "POST",
                    "/api/bosses/invitations/$inviteId/accept",
                    JSONObject().put("operationId", op()),
                )
            } catch (error: ApiError) {
                if (isRoomFull(error)) {
                    skipFullRoom(inviteId, db.name(bossId), hasOthers = false)
                    continue
                }
                throw error
            }
            if (accepted.opt("success") == false) {
                val err = accepted.optString("error")
                if (isRoomFullError(err)) {
                    skipFullRoom(inviteId, db.name(bossId), hasOthers = false)
                    continue
                }
                logBattle("не принял: $err")
                return null
            }
            val battleId = accepted.obj("invitation")?.optString("battleId").orEmpty()
                .ifBlank { invite.optString("battleId") }
            if (battleId.isBlank()) return null
            logBattle("Приоритет: принимаю приглашение на босса ${db.name(bossId)} от $peer")
            setEngineActivity("Бой · ${db.name(bossId)}")
            return ActiveFight(battleId, bossId, seedFromAccept(accepted, invite))
        }
        return null
    }

    private fun inviteFor(api: GameApi, bossId: Int): JSONObject? {
        val items = pendingInvites(api) ?: return null
        for (i in 0 until items.length()) {
            val invite = items.optJSONObject(i) ?: continue
            val inviteId = invite.optString("invitationId")
            if (inviteId.isNotBlank() && inviteId in skippedInvites) continue
            if (invite.n("bossId") == bossId) return invite
        }
        return null
    }

    private fun pendingInvites(api: GameApi): JSONArray? {
        val payload =
            api.obj("GET", "/api/bosses/invitations", query = "direction=incoming&status=pending")
        val items = payload.optJSONArray("items") ?: return null
        forgetGoneInvites(items)
        return items
    }

    private fun forgetGoneInvites(items: JSONArray) {
        if (skippedInvites.isEmpty()) return
        val live = HashSet<String>()
        for (i in 0 until items.length()) {
            val id = items.optJSONObject(i)?.optString("invitationId").orEmpty()
            if (id.isNotBlank()) live.add(id)
        }
        skippedInvites.retainAll(live)
    }

    private fun seedFromAccept(accepted: JSONObject, invite: JSONObject): JSONObject? =
        accepted.obj("battle")
            ?: accepted.obj("invitation")?.obj("battle")
            ?: invite.obj("battle")

    private fun skipFullRoom(inviteId: String, bossName: String, hasOthers: Boolean) {
        if (inviteId.isNotBlank()) skippedInvites.add(inviteId)
        if (hasOthers) {
            logBattle("комната $bossName полная, дальше по очереди")
        } else {
            logBattle("комната $bossName полная, жду другое приглашение")
        }
    }

    private fun isRoomFull(error: ApiError): Boolean {
        if (error.status != 409) return false
        val text = buildString {
            append(error.message.orEmpty())
            when (val payload = error.payload) {
                is JSONObject -> append(payload.toString())
                null -> {}
                else -> append(payload.toString())
            }
        }.lowercase()
        return "room_full" in text
    }

    private fun isRoomFullError(err: String): Boolean = "room_full" in err.lowercase()

    private fun inThis(battle: JSONObject, playerId: Int): Boolean {
        val people = battle.optJSONArray("participants") ?: return false
        for (i in 0 until people.length()) {
            if (people.optJSONObject(i)?.optInt("playerId") == playerId) return true
        }
        return false
    }

    /** После стопа/рестарта: подцепиться к активному бою из очереди, если сервер его ещё ведёт. */
    private fun resumeOngoingBattle(
        api: GameApi,
        db: DropDb,
        order: List<Triple<String, Int, BossPick>>,
        playerId: Int,
        stopped: () -> Boolean,
    ): ActiveFight? {
        for ((_, bossId, _) in order) {
            if (stopped()) return null
            try {
                val card = api.obj("GET", "/api/bosses/$bossId")
                val active = card.obj("activeBattle") ?: continue
                if (active.optString("status").lowercase() != "active") continue
                if (!inThis(active, playerId)) continue
                val battleId = active.optString("battleId").trim()
                if (battleId.isEmpty()) continue
                db.syncFromCard(card)
                logBattle("Возобновляю бой с ${db.name(bossId)} (подключение к каналу)")
                setEngineActivity("Бой · ${db.name(bossId)}")
                return ActiveFight(battleId, bossId, active)
            } catch (_: Exception) {
                continue
            }
        }
        return null
    }

}

private data class SideDue(val worksAt: Long, val chestsAt: Long, val craftAt: Long, val hospitalAt: Long)
