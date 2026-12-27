package madhouse.bot.engine.domain

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import madhouse.bot.data.BotConfig
import madhouse.bot.data.HospitalBossCatalog
import madhouse.bot.data.HospitalBossView
import madhouse.bot.data.HospitalCraftSettings
import madhouse.bot.data.HospitalSnapshot
import madhouse.bot.data.cleanText
import madhouse.bot.data.hospitalLootName
import madhouse.bot.data.hospitalStateOf
import madhouse.bot.data.hospitalTitle
import madhouse.bot.data.JsonConfig
import madhouse.bot.data.JsonFiles
import madhouse.bot.data.normalizeHospitalDamage
import madhouse.bot.data.HospitalDropFlags
import madhouse.bot.data.clothingPieceDropped
import madhouse.bot.data.ornamentPieceDropped
import madhouse.bot.data.parseHospitalBossCatalog
import madhouse.bot.data.parseHospitalSnapshot
import madhouse.bot.data.productCount
import madhouse.bot.data.weaponStock
import madhouse.bot.engine.EngineRuntime
import madhouse.bot.engine.network.ApiError
import madhouse.bot.engine.network.GameApi
import madhouse.bot.engine.network.Stopped
import madhouse.bot.engine.network.op
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.URLEncoder
import java.time.Instant
import kotlin.math.ceil

private val fallbackWeaponDamage = mapOf("scalpel" to 200, "syringe" to 505, "shock" to 700)
private const val strikePauseMs = 2_000L
private const val rateLimitPauseMs = 6_000L
private val healOrder = listOf("drip", "bandage", "zelenka")
private const val minJoinMillis = 180_000L
private const val healthMargin = 0.05
private val strikePacks = intArrayOf(1, 5, 10, 50, 100)
private const val rewardPercent = 3
private const val boostPeriodMs = 60_000L

/**
 * Бои лечебницы идут своей корутиной и не ждут очередь основной игры.
 * Поток вызывает [run] и крутит его, пока бот не остановлен.
 */
class HospitalFightLoop(
    private val filesDir: File,
    private val stopped: () -> Boolean,
) {
    private var waitCollect = false
    private var stockFloor = 0

    suspend fun run(api: GameApi) {
        var cursor = 0
        var gateNote = ""
        while (!stopped()) {
            try {
                cursor = turn(api, cursor, gateNote).let { (next, note) ->
                    gateNote = note
                    next
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Stopped) {
                break
            } catch (error: Exception) {
                logHospitalFight("бой: ${error.message ?: error.javaClass.simpleName}")
                delay(8_000)
            }
        }
    }

    private suspend fun turn(api: GameApi, cursor: Int, gateNote: String): Pair<Int, String> {
        val settings = loadSettings()
        val queuedIds = settings.fights.bosses.filterValues { it.enabled }.keys
        if (queuedIds.isEmpty()) {
            delay(15_000)
            return cursor to gateNote
        }
        val state = readState(api)
        val stock = state.weaponStock()
        if (waitCollect && stock <= stockFloor) {
            val note = "Оружия $stock, жду следующий сбор"
            if (note != gateNote) logHospitalFight(note)
            delay(20_000)
            return cursor to note
        }
        if (waitCollect) {
            waitCollect = false
            logHospitalFight("Сбор пришёл, оружия $stock")
        }
        val catalog = loadHospitalBosses(api)
        publishHospitalBosses(catalog)
        val queued = catalog.floors.flatMap { it.bosses }.filter { settings.fights.boss(it.id).enabled }
        if (queued.isEmpty()) {
            delay(15_000)
            return cursor to ""
        }
        val open = queued.filter { boss ->
            val pick = settings.fights.boss(boss.id)
            !skipFinished(boss, pick.stop) && boss.isOpen
        }
        if (open.isEmpty()) {
            delay(15_000)
            return cursor to ""
        }
        val percent = normalizeHospitalDamage(settings.fights.damagePercent)
        val active = fightOf(api.obj("GET", "/api/clan-hub/fights/current"))
        if (active != null && active.optString("status") == "active") {
            val activePick = settings.fights.boss(active.optInt("bossId"))
            val activeInvite = if (activePick.approach == "solo" && isHost(active)) activePick.invite else "none"
            play(api, active, percent, activeInvite)
            return cursor to ""
        }
        val invites = api.obj("GET", "/api/clan-hub/fights/invitations").optJSONArray("invitations")
        for (boss in open) {
            if (stopped()) throw Stopped()
            val offer = acceptableInvite(invites, boss, percent) ?: continue
            val maxHealth = offer.optInt("bossMaxHealth", boss.health)
            if (!canCover(state, maxHealth, percent)) continue
            logHospitalFight("${boss.name}: вход, HP ${offer.optInt("bossHealth")}/$maxHealth")
            val joined = postFight(
                api,
                "/api/clan-hub/fights/${offer.optString("fightId")}/join",
                JSONObject().put("operationId", op("hub-join")),
            )
            val fight = fightOf(joined)
            if (fight == null) {
                logHospitalFight("${boss.name}: не вошёл: ${joined.optString("error").ifBlank { "нет боя" }}")
                continue
            }
            play(api, fight, percent)
            return cursor to ""
        }
        for (boss in open) {
            if (stopped()) throw Stopped()
            val pick = settings.fights.boss(boss.id)
            if (pick.approach != "solo") continue
            if (!canCover(state, boss.health, percent)) continue
            val started = postFight(
                api,
                "/api/clan-hub/fights/start",
                JSONObject().put("operationId", op("hub-start")).put("bossId", boss.id),
            )
            val fight = fightOf(started)
            if (fight == null) {
                logHospitalFight("${boss.name}: не создал бой: ${started.optString("error").ifBlank { "нет боя" }}")
                continue
            }
            logHospitalFight("${boss.name}: создал бой")
            val ready = if (fight.optJSONArray("fighters") == null) {
                refresh(api, fight) ?: fight
            } else {
                fight
            }
            play(api, ready, percent, pick.invite)
            return cursor to ""
        }
        val note = coverageNote(state, open, percent)
        if (note != gateNote) logHospitalFight(note)
        delay(if (needsScalpels(state, open, percent)) 20_000 else 12_000)
        return cursor to note
    }

    private suspend fun play(api: GameApi, seed: JSONObject, percent: Int, invite: String = "none") {
        var fight = seed
        val bossId = fight.optInt("bossId")
        val name = fight.optString("bossName").ifBlank { catalogName(bossId) }.ifBlank { "босс $bossId" }
        var dry = false
        var quota = false
        var toldStop = false
        var toldClan = false
        var shockTold = ""
        var medicineTold = ""
        var openingStrikeDone = false
        var nextShockBoostAt = 0L
        var nextMedicineBoostAt = 0L
        var gateAt = 0L
        try {
        coroutineScope {
        val friends = if (invite == "all") FriendLoad() else null
        val friendJob: Job? = if (friends == null) {
            null
        } else {
            async {
                while (!stopped()) {
                    try {
                        friends.ids = friendIds(api)
                        friends.ready = true
                        return@async
                    } catch (error: CancellationException) {
                        throw error
                    } catch (error: Stopped) {
                        throw error
                    } catch (error: Exception) {
                        logHospitalFight("$name: друзей не прочитал: ${error.message ?: error.javaClass.simpleName}")
                        delay(5_000)
                    }
                }
            }
        }
        try {
        while (!stopped()) {
            publishHospitalFight(fight, name)
            val status = fight.optString("status")
            if (status.isNotBlank() && status != "active") {
                finish(api, fight, name, bossId)
                return@coroutineScope
            }
            rememberInvites(api, fight, name, invite, gateAt, toldStop, toldClan, friends).let {
                gateAt = it.at
                toldStop = it.toldStop
                toldClan = it.toldClan
            }
            val medicineBoost = loadSettings().fights.boostMedicine
            if (isDown(fight)) {
                val started = System.currentTimeMillis()
                val healed = heal(api, fight) ?: useBoostMedicine(api, fight, name, medicineTold).fight
                if (healed != null) {
                    fight = healed
                    if (medicineBoost) nextMedicineBoostAt = System.currentTimeMillis() + boostPeriodMs
                    rememberInvites(api, fight, name, invite, gateAt, toldStop, toldClan, friends).let {
                        gateAt = it.at
                        toldStop = it.toldStop
                        toldClan = it.toldClan
                    }
                    pauseForStrike(started)
                    continue
                }
                delay(2_000)
                fight = refresh(api, fight) ?: return@coroutineScope
                continue
            }
            if (!quota && quotaReached(fight, percent)) {
                val dealt = dealtOf(fight)
                val max = bossMaxOf(fight)
                logHospitalFight("$name: $percent% есть, $dealt из $max, дальше не бью")
                quota = true
            }
            if (quota) {
                rememberInvites(api, fight, name, invite, gateAt, toldStop, toldClan, friends).let {
                    gateAt = it.at
                    toldStop = it.toldStop
                    toldClan = it.toldClan
                }
                delay(5_000)
                fight = refresh(api, fight) ?: return@coroutineScope
                continue
            }
            if (needsHeal(fight)) {
                val started = System.currentTimeMillis()
                val healed = heal(api, fight)
                if (healed != null) {
                    fight = healed
                    if (medicineBoost) nextMedicineBoostAt = System.currentTimeMillis() + boostPeriodMs
                    rememberInvites(api, fight, name, invite, gateAt, toldStop, toldClan, friends).let {
                        gateAt = it.at
                        toldStop = it.toldStop
                        toldClan = it.toldClan
                    }
                    pauseForStrike(started)
                    continue
                }
                if (isDown(fight)) {
                    delay(2_000)
                    fight = refresh(api, fight) ?: return@coroutineScope
                    continue
                }
            }
            val boosts = loadSettings().fights
            if (boosts.boostMedicine && !openingStrikeDone) {
                val weapon = cheapestWeapon(fight)
                if (weapon == null) {
                    if (medicineTold != "medicine-weapon") {
                        logHospitalFight("$name: для первого удара перед аптечкой нет оружия")
                        medicineTold = "medicine-weapon"
                    }
                    openingStrikeDone = true
                } else {
                    val started = System.currentTimeMillis()
                    val struck = strike(api, fight, weapon.id, 1, name)
                    if (struck == null) {
                        delay(rateLimitPauseMs)
                        fight = refresh(api, fight) ?: return@coroutineScope
                        continue
                    }
                    fight = struck
                    openingStrikeDone = true
                    rememberInvites(api, fight, name, invite, gateAt, toldStop, toldClan, friends).let {
                        gateAt = it.at
                        toldStop = it.toldStop
                        toldClan = it.toldClan
                    }
                    pauseForStrike(started)
                    continue
                }
            }
            if (boosts.boostMedicine && openingStrikeDone && healthBelowMax(fight) && System.currentTimeMillis() >= nextMedicineBoostAt && !windowActive(fight, "adrenaline")) {
                val started = System.currentTimeMillis()
                val boosted = useBoostMedicine(api, fight, name, medicineTold)
                if (boosted.told != medicineTold) medicineTold = boosted.told
                if (boosted.fight != null) {
                    fight = boosted.fight
                    nextMedicineBoostAt = System.currentTimeMillis() + boostPeriodMs
                    rememberInvites(api, fight, name, invite, gateAt, toldStop, toldClan, friends).let {
                        gateAt = it.at
                        toldStop = it.toldStop
                        toldClan = it.toldClan
                    }
                    pauseForStrike(started)
                    continue
                }
            }
            if (boosts.boostShock && !isDown(fight) && System.currentTimeMillis() >= nextShockBoostAt && !windowActive(fight, "overload")) {
                val started = System.currentTimeMillis()
                val boosted = applyShockBoost(api, fight, name, shockTold)
                if (boosted.told != shockTold) shockTold = boosted.told
                if (boosted.fight != null) {
                    fight = boosted.fight
                    if (!boosted.rateLimited) nextShockBoostAt = System.currentTimeMillis() + boostPeriodMs
                    rememberInvites(api, fight, name, invite, gateAt, toldStop, toldClan, friends).let {
                        gateAt = it.at
                        toldStop = it.toldStop
                        toldClan = it.toldClan
                    }
                    if (boosted.rateLimited) {
                        delay(rateLimitPauseMs)
                    } else {
                        pauseForStrike(started)
                    }
                    continue
                }
            }
            val weapon = cheapestWeapon(fight)
            if (weapon == null) {
                if (!dry) {
                    logHospitalFight("$name: оружие кончилось на ${dealtOf(fight)}, досматриваю бой")
                    markDry(api)
                    dry = true
                }
                rememberInvites(api, fight, name, invite, gateAt, toldStop, toldClan, friends).let {
                    gateAt = it.at
                    toldStop = it.toldStop
                    toldClan = it.toldClan
                }
                delay(5_000)
                fight = refresh(api, fight) ?: return@coroutineScope
                continue
            }
            val dose = strikeDose(fight, percent, weapon)
            val started = System.currentTimeMillis()
            val struck = strike(api, fight, weapon.id, dose, name)
            if (struck == null) {
                delay(rateLimitPauseMs)
                fight = refresh(api, fight) ?: return@coroutineScope
                continue
            }
            fight = struck
            rememberInvites(api, fight, name, invite, gateAt, toldStop, toldClan, friends).let {
                gateAt = it.at
                toldStop = it.toldStop
                toldClan = it.toldClan
            }
            pauseForStrike(started)
        }
        } finally {
            friendJob?.cancel()
        }
        }
        } catch (_: FightOver) {
            logHospitalFight("$name: бой закончился раньше нормы, читаю награды")
            finish(api, endedFight(api, fight), name, bossId)
        } finally {
            EngineRuntime.hospital.clearFight()
        }
    }

    private suspend fun pauseForStrike(startedAt: Long) {
        val left = strikePauseMs - (System.currentTimeMillis() - startedAt)
        if (left > 0) delay(left)
    }

    private suspend fun rememberInvites(
        api: GameApi,
        fight: JSONObject,
        name: String,
        invite: String,
        gateAt: Long,
        toldStop: Boolean,
        toldClan: Boolean,
        friends: FriendLoad?,
    ): InviteGate {
        val (next, stop, clan) = tickInvites(api, fight, name, invite, gateAt, toldStop, toldClan, friends)
        return InviteGate(next, stop, clan)
    }

    private suspend fun tickInvites(
        api: GameApi,
        fight: JSONObject,
        name: String,
        invite: String,
        gateAt: Long,
        toldStop: Boolean,
        toldClan: Boolean,
        friends: FriendLoad?,
    ): Triple<Long, Boolean, Boolean> {
        if (invite == "clan") {
            if (!toldClan) {
                logHospitalFight("$name: приглашение соклановцев в лечебнице пока не шлю, в запросе только друзья")
            }
            return Triple(gateAt, toldStop, true)
        }
        if (invite != "all") return Triple(gateAt, toldStop, toldClan)
        val hp = bossHpLong(fight)
        val max = bossMaxLong(fight)
        if (max > 0 && hp * 2 < max) {
            if (!toldStop) {
                logHospitalFight("$name: у босса меньше половины здоровья ($hp/$max), приглашения прекращены")
            }
            return Triple(gateAt, true, toldClan)
        }
        if (System.currentTimeMillis() < gateAt) return Triple(gateAt, toldStop, toldClan)
        val pending = friends ?: return Triple(Long.MAX_VALUE, toldStop, toldClan)
        if (!pending.ready) return Triple(gateAt, toldStop, toldClan)
        val ids = pending.ids ?: return Triple(gateAt, toldStop, toldClan)
        val fightId = fight.optString("fightId")
        if (fightId.isBlank()) return Triple(gateAt, toldStop, toldClan)
        val ok = inviteFriends(api, fightId, name, ids)
        val next = System.currentTimeMillis() + if (ok) 31_000 else 2_000
        return Triple(next, toldStop, toldClan)
    }

    private fun markDry(api: GameApi) {
        val left = try {
            readState(api).weaponStock()
        } catch (_: Exception) {
            0
        }
        if (left > 0) return
        waitCollect = true
        stockFloor = 0
    }

    private fun finish(api: GameApi, fight: JSONObject, name: String, bossId: Int) {
        val status = fight.optString("status")
        val cards = cardsOf(api, fight)
        if (cards == null || cards.length() == 0) {
            logHospitalFight("$name: бой $status, карточек нет")
        } else {
            val lines = (0 until cards.length()).mapNotNull { index ->
                cards.optJSONObject(index)?.let { cardLine(it) }
            }
            logHospitalFight("$name: $status, ${lines.joinToString("; ")}")
            lines.filter { isUniqueDrop(it) }.forEach { line ->
                val text = "$name: $line"
                EngineRuntime.bridge.postHospitalDrop(text)
                EngineRuntime.bridge.postUniqueDropAlert(text)
            }
        }
        if (hospitalFightWon(fight)) {
            EngineRuntime.hospital.addSessionKill(bossId)
        }
        val catalog = loadHospitalBosses(api)
        publishHospitalBosses(catalog)
        val boss = catalog.floors.flatMap { it.bosses }.find { it.id == bossId }
        if (boss != null && boss.allUniqueCollected() && loadSettings().fights.boss(bossId).stop != "never") {
            disarm(bossId)
            logHospitalFight("$name: уникальный лут собран, снял с очереди")
        }
    }

    private fun skipFinished(boss: HospitalBossView, stop: String): Boolean {
        if (stop == "never" || !boss.allUniqueCollected()) return false
        disarm(boss.id)
        logHospitalFight("${boss.name}: уникальный лут собран, снял с очереди")
        return true
    }

    private fun disarm(id: Int) {
        val file = File(filesDir, BotConfig.FILE_NAME)
        val root = try {
            if (!file.isFile) return
            JSONObject(file.readText(Charsets.UTF_8))
        } catch (_: Exception) {
            return
        }
        val row = root.optJSONObject("hospital")
            ?.optJSONObject("fights")
            ?.optJSONObject("bosses")
            ?.optJSONObject(id.toString())
            ?: return
        if (!JsonConfig.yesFlag(row.opt("enabled"))) return
        row.put("enabled", "no")
        JsonFiles.writeJson(file, root)
    }

    private fun strike(api: GameApi, fight: JSONObject, weaponId: String, dose: Int, name: String): JSONObject? {
        val id = fight.optString("fightId")
        if (id.isBlank()) return null
        val before = dealtOf(fight)
        return try {
            val response = api.obj(
                "POST",
                "/api/clan-hub/fights/$id/strike",
                JSONObject()
                    .put("operationId", op("hub-strike"))
                    .put("weaponId", weaponId)
                    .put("dose", dose),
            )
            val err = response.optString("error")
            if (response.opt("success") == false && isFightOverCode(err)) throw FightOver()
            val next = response.optJSONObject("fight") ?: fight
            if (response.opt("success") == false) {
                logHospitalFight("$name: ${hospitalTitle(weaponId)} x$dose: ${err.ifBlank { "отказ" }}")
            } else {
                logHospitalFight(strikeLine(name, weaponId, dose, before, response, next))
            }
            next
        } catch (error: ApiError) {
            when {
                error.status == 429 -> {
                    logHospitalFight("$name: лимит ударов, пауза 6 с")
                    null
                }
                isFightOver(error) -> throw FightOver()
                else -> {
                    logHospitalFight("$name: ${hospitalTitle(weaponId)} x$dose: ${strikeError(error)}")
                    fight
                }
            }
        }
    }

    private fun heal(api: GameApi, fight: JSONObject): JSONObject? {
        val id = fight.optString("fightId")
        val chosen = strongestMedicine(selfOf(fight)?.optJSONObject("arsenal")?.optJSONArray("medicines"))
        if (chosen == null || id.isBlank()) return null
        return try {
            val response = api.obj(
                "POST",
                "/api/clan-hub/fights/$id/heal",
                JSONObject().put("operationId", op("hub-heal")).put("medicineId", chosen),
            )
            val err = response.optString("error")
            if (response.opt("success") == false && isFightOverCode(err)) throw FightOver()
            if (response.opt("success") == false) {
                null
            } else {
                logHospitalFight("лечусь: ${hospitalTitle(chosen)}")
                response.optJSONObject("fight")
            }
        } catch (error: ApiError) {
            if (isFightOver(error)) throw FightOver() else null
        }
    }

    private fun refresh(api: GameApi, fight: JSONObject): JSONObject? {
        val id = fight.optString("fightId")
        if (id.isBlank()) return null
        return try {
            fightOf(api.obj("GET", "/api/clan-hub/fights/$id"))
                ?: fightOf(api.obj("GET", "/api/clan-hub/fights/current"))
        } catch (error: ApiError) {
            if (isFightOver(error)) throw FightOver() else throw error
        }
    }

    private fun endedFight(api: GameApi, fight: JSONObject): JSONObject {
        val id = fight.optString("fightId")
        if (id.isBlank()) return fight.put("status", "ended")
        val loaded = try {
            fightOf(api.obj("GET", "/api/clan-hub/fights/$id"))
        } catch (_: Exception) {
            null
        }
        if (loaded != null && loaded.optString("status") != "active") return loaded
        val result = try {
            api.obj("GET", "/api/clan-hub/fights/$id/result")
        } catch (_: Exception) {
            null
        }
        val ended = loaded ?: JSONObject(fight.toString())
        val resultNode = result?.optJSONObject("result") ?: result
        if (resultNode != null && ended.optJSONObject("result") == null) {
            ended.put("result", resultNode)
        }
        if (ended.optString("status").isBlank() || ended.optString("status") == "active") {
            ended.put("status", "ended")
        }
        return ended
    }

    private fun cardsOf(api: GameApi, fight: JSONObject): JSONArray? {
        fight.optJSONObject("result")?.optJSONArray("cards")?.let { return it }
        val id = fight.optString("fightId")
        if (id.isBlank()) return null
        val payload = try {
            api.obj("GET", "/api/clan-hub/fights/$id/result")
        } catch (_: Exception) {
            return null
        }
        return payload.optJSONObject("result")?.optJSONArray("cards") ?: payload.optJSONArray("cards")
    }

    private suspend fun inviteFriends(api: GameApi, fightId: String, name: String, ids: List<Long>): Boolean {
        if (fightId.isBlank()) return true
        if (ids.isEmpty()) {
            logHospitalFight("$name: друзей для приглашения нет")
            return true
        }
        var invited = 0
        var filtered = 0
        for (chunk in ids.chunked(100)) {
            if (stopped()) throw Stopped()
            val sent = try {
                api.obj(
                    "POST",
                    "/api/clan-hub/fights/$fightId/invite",
                    JSONObject().put("playerIds", JSONArray(chunk)),
                )
            } catch (error: ApiError) {
                if (error.status == 429) {
                    logHospitalFight("$name: лимит приглашений, повтор через 2 с")
                    return false
                }
                logHospitalFight("$name: не пригласил: ${error.message ?: "ошибка"}")
                return true
            }
            if (sent.opt("success") == false) {
                logHospitalFight("$name: не пригласил: ${sent.optString("error").ifBlank { "ошибка" }}")
                return true
            }
            invited += sent.optJSONArray("invited")?.length() ?: 0
            filtered += sent.optJSONArray("filtered")?.length() ?: 0
        }
        logHospitalFight("$name: пригласил $invited, пропустил $filtered")
        return true
    }

    private suspend fun friendIds(api: GameApi): List<Long> {
        val found = linkedSetOf<Long>()
        var cursor: String? = null
        val seen = mutableSetOf<String>()
        repeat(500) {
            if (stopped()) throw Stopped()
            val query = buildString {
                append("limit=100")
                if (!cursor.isNullOrBlank()) {
                    append("&cursor=")
                    append(URLEncoder.encode(cursor, Charsets.UTF_8.name()))
                }
            }
            val page = api.obj("GET", "/api/friends", query = query)
            val items = page.optJSONArray("items") ?: JSONArray()
            for (index in 0 until items.length()) {
                val item = items.optJSONObject(index) ?: continue
                val player = item.optJSONObject("player") ?: item
                val id = longId(player, "playerId") ?: continue
                if (id > 0) found.add(id)
            }
            val next = page.optString("nextCursor", "")
            if (next.isBlank() || next == "null" || !seen.add(next)) return found.toList()
            cursor = next
            delay(250)
        }
        return found.toList()
    }

    private fun postFight(api: GameApi, path: String, body: JSONObject): JSONObject =
        try {
            api.obj("POST", path, body)
        } catch (error: ApiError) {
            (error.payload as? JSONObject) ?: JSONObject().put("success", false).put("error", error.message)
        }

    private fun readState(api: GameApi): HospitalSnapshot {
        val state = api.obj("GET", "/api/clan-hub/state")
        publishHospital(state)
        return parseHospitalSnapshot(state)
    }

    private fun loadSettings(): HospitalCraftSettings {
        val file = File(filesDir, BotConfig.FILE_NAME)
        val root = if (!file.isFile) JSONObject() else JSONObject(file.readText(Charsets.UTF_8))
        return JsonConfig.parseHospitalCraft(root)
    }

    private fun catalogName(bossId: Int): String =
        EngineRuntime.hospital.bosses.value.floors.flatMap { it.bosses }.find { it.id == bossId }?.name.orEmpty()

    private fun applyShockBoost(api: GameApi, fight: JSONObject, name: String, told: String): BoostStep {
        var note = told
        if (!boostTalents(api).overload) {
            if (note != "shock-talent") {
                logHospitalFight("$name: усиление шокером включено, но таланта Перегрузка нет")
                note = "shock-talent"
            }
            return BoostStep(null, note)
        }
        if (weaponCount(fight, "shock") <= 0) {
            if (note != "shock") {
                logHospitalFight("$name: для Перегрузки нет Электрошока")
                note = "shock"
            }
            return BoostStep(null, note)
        }
        val before = selfOf(fight)?.optInt("strikes", 0) ?: 0
        val struck = strike(api, fight, "shock", 1, name)
        if (struck == null) return BoostStep(fight, note, rateLimited = true)
        val after = selfOf(struck)?.optInt("strikes", 0) ?: 0
        if (after > before || windowActive(struck, "overload")) {
            return BoostStep(struck, note)
        }
        if (note != "shock-fail") {
            logHospitalFight("$name: Электрошок для Перегрузки не прошёл, бью без этого усиления")
            note = "shock-fail"
        }
        return BoostStep(null, note)
    }

    private fun useBoostMedicine(api: GameApi, fight: JSONObject, name: String, told: String): BoostStep {
        var note = told
        if (!boostTalents(api).adrenaline) {
            if (note != "medicine-talent") {
                logHospitalFight("$name: усиление аптечкой включено, но таланта Адреналин нет")
                note = "medicine-talent"
            }
            return BoostStep(null, note)
        }
        val medicine = weakestMedicine(selfOf(fight)?.optJSONObject("arsenal")?.optJSONArray("medicines"))
        if (medicine == null) {
            if (note != "medicine") {
                logHospitalFight("$name: для Адреналина нет медикамента")
                note = "medicine"
            }
            return BoostStep(null, note)
        }
        val used = useMedicine(api, fight, medicine, "$name: адреналин")
        if (used != null) return BoostStep(used, note)
        if (note != "medicine-fail") {
            logHospitalFight("$name: медикамент для Адреналина не прошёл, бью без этого усиления")
            note = "medicine-fail"
        }
        return BoostStep(null, note)
    }

    private fun useMedicine(api: GameApi, fight: JSONObject, medicineId: String, logLine: String): JSONObject? {
        val id = fight.optString("fightId")
        if (id.isBlank()) return null
        return try {
            val response = api.obj(
                "POST",
                "/api/clan-hub/fights/$id/heal",
                JSONObject().put("operationId", op("hub-heal")).put("medicineId", medicineId),
            )
            val err = response.optString("error")
            if (response.opt("success") == false && isFightOverCode(err)) throw FightOver()
            if (response.opt("success") == false) {
                logHospitalFight("$logLine: ${err.ifBlank { "отказ" }}")
                null
            } else {
                logHospitalFight("$logLine, ${hospitalTitle(medicineId)}")
                response.optJSONObject("fight")
            }
        } catch (error: ApiError) {
            if (isFightOver(error)) throw FightOver() else null
        }
    }
}

fun loadHospitalBosses(api: GameApi): HospitalBossCatalog {
    val first = api.obj("GET", "/api/clan-hub/bosses", query = "floor=1")
    val open = first.optInt("openFloor", 1).coerceIn(1, 8)
    val pages = mutableListOf(first)
    for (floor in 2..open) {
        pages.add(api.obj("GET", "/api/clan-hub/bosses", query = "floor=$floor"))
    }
    return parseHospitalBossCatalog(pages, loadHospitalDropFlags(api))
}

private fun loadHospitalDropFlags(api: GameApi): HospitalDropFlags {
    val clothing = mutableSetOf<Int>()
    var clothingLoaded = false
    for (category in 1..9) {
        val payload = try {
            api.obj("GET", "/api/clothing/by-category/$category")
        } catch (_: Exception) {
            continue
        }
        clothingLoaded = true
        val items = payload.optJSONArray("items") ?: continue
        for (index in 0 until items.length()) {
            val item = items.optJSONObject(index) ?: continue
            val itemId = item.optInt("itemId", item.optInt("id", 0))
            if (itemId > 0 && clothingPieceDropped(item)) clothing += itemId
        }
    }
    val ornaments = mutableSetOf<Int>()
    var ornamentsLoaded = false
    for (zoneId in 1..ornamentZoneCount) {
        val payload = try {
            ornamentZonePayload(api.request("GET", "/api/ornaments/zones/$zoneId"))
        } catch (_: Exception) {
            continue
        } ?: continue
        ornamentsLoaded = true
        collectOrnamentDrops(payload, ornaments)
    }
    return HospitalDropFlags(
        clothing = clothing,
        ornaments = ornaments,
        loaded = clothingLoaded || ornamentsLoaded,
    )
}

private const val ornamentZoneCount = 15

private fun ornamentZonePayload(raw: Any?): JSONObject? = when (raw) {
    is JSONObject -> raw
    is JSONArray -> JSONObject().put("items", raw)
    else -> null
}

private fun collectOrnamentDrops(payload: JSONObject, into: MutableSet<Int>) {
    val items = payload.optJSONArray("items") ?: return
    for (index in 0 until items.length()) {
        val item = items.optJSONObject(index) ?: continue
        val elementId = item.optInt("elementId", item.optInt("id", 0))
        if (elementId > 0 && ornamentPieceDropped(item)) into += elementId
    }
}

fun publishHospitalBosses(catalog: HospitalBossCatalog) {
    EngineRuntime.hospital.publishBosses(catalog)
}

private fun weaponDamage(state: HospitalSnapshot, id: String): Int {
    val live = state.products.find { it.id == id }?.damage ?: 0
    return if (live > 0) live else fallbackWeaponDamage[id] ?: 0
}

private fun damageNeeded(bossHealth: Int, percent: Int): Int {
    if (bossHealth <= 0) return Int.MAX_VALUE
    return ceil(bossHealth * percent / 100.0).toInt().coerceAtLeast(1)
}

private fun stockDamage(state: HospitalSnapshot): Int =
    listOf("scalpel", "syringe", "shock").sumOf { id ->
        state.productCount(id) * weaponDamage(state, id)
    }

private fun canCover(state: HospitalSnapshot, bossHealth: Int, percent: Int): Boolean {
    if (bossHealth <= 0) return false
    return stockDamage(state) >= damageNeeded(bossHealth, percent)
}

private fun needsScalpels(state: HospitalSnapshot, bosses: List<HospitalBossView>, percent: Int): Boolean =
    bosses.none { canCover(state, it.health, percent) }

private fun coverageNote(state: HospitalSnapshot, bosses: List<HospitalBossView>, percent: Int): String {
    val cheapest = bosses.minByOrNull { damageNeeded(it.health, percent) } ?: return "Жду оружие"
    val need = damageNeeded(cheapest.health, percent)
    val have = stockDamage(state)
    if (have >= need) return "Подходящих приглашений нет"
    return "Жду оружие: урона $have из $need на ${cheapest.name}"
}

private fun acceptableInvite(invites: JSONArray?, boss: HospitalBossView, percent: Int): JSONObject? {
    if (invites == null) return null
    var best: JSONObject? = null
    var bestShare = -1.0
    val now = System.currentTimeMillis()
    for (index in 0 until invites.length()) {
        val row = invites.optJSONObject(index) ?: continue
        if (row.optInt("bossId") != boss.id) continue
        if (row.optBoolean("isBossOpen") == false) continue
        val maxFighters = row.optInt("maxFighters", 15)
        if (row.optInt("fighters", 0) >= maxFighters) continue
        val maxHealth = row.optInt("bossMaxHealth", 0)
        val health = row.optInt("bossHealth", 0)
        if (maxHealth <= 0) continue
        val share = health.toDouble() / maxHealth
        if (share + 0.0001 < percent / 100.0 + healthMargin) continue
        val ends = try {
            Instant.parse(row.optString("endsAt")).toEpochMilli()
        } catch (_: Exception) {
            continue
        }
        if (ends - now < minJoinMillis) continue
        if (share > bestShare) {
            best = row
            bestShare = share
        }
    }
    return best
}

private fun fightOf(payload: JSONObject?): JSONObject? {
    if (payload == null) return null
    val wrapped = payload.optJSONObject("fight")
    if (wrapped != null && wrapped.optString("fightId").isNotBlank()) return wrapped
    if (payload.optString("fightId").isNotBlank()) return payload
    return null
}

private fun selfOf(fight: JSONObject): JSONObject? = fight.optJSONObject("self")

private fun dealtOf(fight: JSONObject): Int = selfOf(fight)?.optInt("damage", 0) ?: 0

private fun strikeLine(
    name: String,
    weaponId: String,
    dose: Int,
    before: Int,
    response: JSONObject,
    next: JSONObject,
): String {
    val hit = response.optJSONObject("hit")
        ?: response.optJSONObject("strike")
        ?: response.optJSONArray("hits")?.optJSONObject(0)
    val damage = positiveNumber(hit, "damage")
        ?: (dealtOf(next) - before).takeIf { it > 0 }
        ?: positiveNumber(response, "damage")
    val used = positiveNumber(hit, "pieces") ?: dose
    val crit = if (strikeCrit(hit) || strikeCrit(response)) " крит" else ""
    val amount = if (damage != null) "$damage " else ""
    return "$name: удар $amount${hospitalTitle(weaponId)} x$used$crit"
}

private fun positiveNumber(obj: JSONObject?, key: String): Int? {
    if (obj == null || !obj.has(key) || obj.isNull(key)) return null
    val value = when (val raw = obj.opt(key)) {
        is Int -> raw
        is Long -> raw.toInt()
        is Double -> raw.toInt()
        is String -> raw.toIntOrNull()
        else -> null
    }
    return value?.takeIf { it > 0 }
}

private fun strikeCrit(obj: JSONObject?): Boolean {
    if (obj == null) return false
    return listOf("critical", "isCrit", "crit").any { key ->
        obj.has(key) && !obj.isNull(key) && obj.optBoolean(key)
    }
}

private fun bossMaxOf(fight: JSONObject): Int {
    val nested = fight.optJSONObject("boss")?.optInt("maxHealth", 0) ?: 0
    if (nested > 0) return nested
    return fight.optInt("bossMaxHealth", 0)
}

private fun quotaReached(fight: JSONObject, percent: Int): Boolean {
    val max = bossMaxOf(fight)
    if (max <= 0) return false
    val need = ceil(max * percent / 100.0).toInt()
    return dealtOf(fight) >= need
}

private fun cheapestWeapon(fight: JSONObject): HeldWeapon? {
    val weapons = selfOf(fight)?.optJSONObject("arsenal")?.optJSONArray("weapons") ?: return null
    var bestId = ""
    var bestDamage = Int.MAX_VALUE
    var bestCount = 0
    for (index in 0 until weapons.length()) {
        val row = weapons.optJSONObject(index) ?: continue
        val count = row.optInt("count", 0)
        if (count <= 0) continue
        val damage = row.optInt("damage", 0)
        if (damage in 1 until bestDamage) {
            bestDamage = damage
            bestCount = count
            bestId = row.optString("id")
        }
    }
    if (bestId.isBlank()) return null
    return HeldWeapon(bestId, bestDamage, bestCount)
}

private fun strikeDose(fight: JSONObject, percent: Int, weapon: HeldWeapon): Int {
    val stock = weapon.count.coerceAtLeast(1)
    if (percent > rewardPercent && reachedShare(fight, rewardPercent)) return 1.coerceAtMost(stock)
    val aim = if (percent > rewardPercent) rewardPercent else percent
    val pieces = piecesStillNeeded(fight, aim, weapon.damage)
    return strikePacks.lastOrNull { it <= pieces && it <= stock } ?: 1
}

private fun reachedShare(fight: JSONObject, percent: Int): Boolean {
    val max = bossMaxOf(fight)
    if (max <= 0) return false
    return dealtOf(fight) >= ceil(max * percent / 100.0).toInt()
}

private fun strikeError(error: ApiError): String {
    val code = (error.payload as? JSONObject)?.optString("error").orEmpty()
    return code.ifBlank { error.message ?: "ошибка" }
}

private fun piecesStillNeeded(fight: JSONObject, percent: Int, hit: Int): Int {
    if (hit <= 0) return 1
    val max = bossMaxOf(fight)
    if (max <= 0) return 1
    val need = ceil(max * percent / 100.0).toInt()
    val left = (need - dealtOf(fight)).coerceAtLeast(1)
    return ceil(left / hit.toDouble()).toInt().coerceAtLeast(1)
}

private class BoostStep(val fight: JSONObject?, val told: String, val rateLimited: Boolean = false)

private class BoostTalents(val overload: Boolean, val adrenaline: Boolean)

private fun boostTalents(api: GameApi): BoostTalents {
    val state = try {
        hospitalStateOf(api.obj("GET", "/api/clan-hub/state"))
    } catch (_: Exception) {
        return BoostTalents(false, false)
    }
    return BoostTalents(
        overload = talentRank(state, "overload") > 0,
        adrenaline = talentRank(state, "adrenaline") > 0,
    )
}

private fun talentRank(state: JSONObject, id: String): Int {
    val talents = state.optJSONObject("talents") ?: return 0
    val keys = talents.keys()
    var best = 0
    while (keys.hasNext()) {
        val rank = talents.optJSONObject(keys.next())?.optJSONObject("ranks")?.optInt(id, 0) ?: 0
        if (rank > best) best = rank
    }
    return best
}

private fun windowActive(fight: JSONObject, key: String): Boolean {
    val windows = selfOf(fight)?.optJSONObject("windows") ?: return false
    if (!windows.has(key) || windows.isNull(key)) return false
    return when (val raw = windows.opt(key)) {
        is Boolean -> raw
        is Number -> windowNumberActive(raw.toLong())
        is String -> windowTextActive(raw)
        is JSONObject -> windowObjectActive(raw)
        else -> false
    }
}

private fun windowNumberActive(value: Long): Boolean {
    if (value <= 0L) return false
    val now = System.currentTimeMillis()
    return when {
        value > 1_000_000_000_000L -> value > now
        value > 1_000_000_000L -> value * 1000L > now
        else -> true
    }
}

private fun windowTextActive(raw: String): Boolean {
    val text = raw.trim()
    if (text.isEmpty() || text == "0" || text.equals("false", true)) return false
    if (text.equals("true", true)) return true
    return try {
        Instant.parse(text).toEpochMilli() > System.currentTimeMillis()
    } catch (_: Exception) {
        true
    }
}

private fun windowObjectActive(raw: JSONObject): Boolean {
    if (raw.optBoolean("active")) return true
    val ends = raw.optString("endsAt").ifBlank { raw.optString("until") }.ifBlank { raw.optString("expiresAt") }
    if (ends.isNotBlank()) return windowTextActive(ends)
    val remaining = raw.optLong("remainingMs", raw.optLong("remaining", 0L))
    return remaining > 0L
}

private fun weaponCount(fight: JSONObject, id: String): Int {
    val weapons = selfOf(fight)?.optJSONObject("arsenal")?.optJSONArray("weapons") ?: return 0
    for (index in 0 until weapons.length()) {
        val row = weapons.optJSONObject(index) ?: continue
        if (row.optString("id") == id) return row.optInt("count", 0).coerceAtLeast(0)
    }
    return 0
}

private fun weakestMedicine(medicine: JSONArray?): String? {
    if (medicine == null) return null
    val have = mutableSetOf<String>()
    for (index in 0 until medicine.length()) {
        val row = medicine.optJSONObject(index) ?: continue
        if (row.optInt("count", 0) > 0) have += row.optString("id")
    }
    return listOf("zelenka", "bandage", "drip").firstOrNull { it in have }
}

private fun strongestMedicine(medicine: JSONArray?): String? {
    if (medicine == null) return null
    val have = mutableSetOf<String>()
    for (index in 0 until medicine.length()) {
        val row = medicine.optJSONObject(index) ?: continue
        if (row.optInt("count", 0) > 0) have += row.optString("id")
    }
    return healOrder.firstOrNull { it in have }
}

private fun selfHealth(fight: JSONObject): Pair<Int, Int>? {
    val self = selfOf(fight) ?: return null
    val maxHealth = self.optInt("maxHealth", 0)
    if (maxHealth <= 0) return null
    return self.optInt("health", 0) to maxHealth
}

private fun isDown(fight: JSONObject): Boolean {
    val (health, _) = selfHealth(fight) ?: return false
    return health <= 0
}

private fun healthBelowMax(fight: JSONObject): Boolean {
    val (health, maxHealth) = selfHealth(fight) ?: return false
    return health < maxHealth
}

private fun needsHeal(fight: JSONObject): Boolean {
    val (health, maxHealth) = selfHealth(fight) ?: return false
    return health <= 0 || health * 100 < maxHealth * 35
}

private fun publishHospitalFight(fight: JSONObject, name: String) {
    val hp = bossHpOf(fight)
    val max = bossMaxOf(fight)
    val hpText = if (max > 0) "${groupHp(hp)}/${groupHp(max)}" else groupHp(hp)
    EngineRuntime.hospital.publishFight("Лечебница · $name · $hpText", "Лечебница · бой · $name")
    EngineRuntime.hospital.postActivity("Лечебница · бой · $name")
}

private class HeldWeapon(val id: String, val damage: Int, val count: Int)

private class FriendLoad {
    @Volatile var ready: Boolean = false
    @Volatile var ids: List<Long>? = null
}

private data class InviteGate(val at: Long, val toldStop: Boolean, val toldClan: Boolean)

private class FightOver : RuntimeException()

private fun isFightOver(error: ApiError): Boolean {
    if (error.status != 409) return false
    val code = (error.payload as? JSONObject)?.optString("error").orEmpty()
    return code.isBlank() || isFightOverCode(code)
}

private fun isFightOverCode(code: String): Boolean =
    code == "clan_boss_fight_over" || code.contains("fight_over")

private fun isHost(fight: JSONObject): Boolean {
    val fighters = fight.optJSONArray("fighters")
    var selfId: Long? = null
    if (fighters != null) {
        for (index in 0 until fighters.length()) {
            val row = fighters.optJSONObject(index) ?: continue
            if (!row.optBoolean("isSelf")) continue
            if (row.optBoolean("isHost")) return true
            selfId = longId(row, "playerId")
        }
    }
    val hostId = longId(fight, "hostId") ?: return false
    return selfId != null && selfId == hostId
}

private fun hospitalFightWon(fight: JSONObject): Boolean {
    val status = fight.optString("status")
    if (status.equals("won", true) || status.equals("victory", true) || status.equals("win", true)) return true
    val hp = bossHpLong(fight)
    val max = bossMaxLong(fight)
    return max > 0 && hp <= 0 && status != "active"
}

private fun longId(obj: JSONObject, key: String): Long? {
    if (!obj.has(key) || obj.isNull(key)) return null
    return when (val value = obj.opt(key)) {
        is Int -> value.toLong()
        is Long -> value
        is Double -> value.toLong()
        is String -> value.toLongOrNull()
        else -> null
    }
}

private fun bossHpOf(fight: JSONObject): Int = bossHpLong(fight).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()

private fun bossHpLong(fight: JSONObject): Long {
    val boss = fight.optJSONObject("boss")
    if (boss != null && boss.has("health")) return boss.optLong("health", 0L).coerceAtLeast(0L)
    if (fight.has("bossHealth")) return fight.optLong("bossHealth", 0L).coerceAtLeast(0L)
    return 0L
}

private fun bossMaxLong(fight: JSONObject): Long {
    val nested = fight.optJSONObject("boss")?.optLong("maxHealth", 0L) ?: 0L
    if (nested > 0L) return nested
    return fight.optLong("bossMaxHealth", 0L).coerceAtLeast(0L)
}

private fun groupHp(value: Int): String =
    value.toString().reversed().chunked(3).joinToString(" ").reversed()

private fun isUniqueDrop(line: String): Boolean =
    line.startsWith("кусок ") || line.startsWith("тату ") || line.startsWith("трофей")

private fun cardLine(card: JSONObject): String {
    val piece = card.optJSONObject("piece")
    if (piece != null) {
        val name = piece.cleanText("name").ifBlank { piece.cleanText("type") }.ifBlank { "вещь" }
        val prefix = if (piece.cleanText("type").contains("ornament")) "тату" else "кусок"
        return "$prefix $name"
    }
    val amount = card.optInt("amount", 0)
    val title = card.cleanText("name").ifBlank {
        hospitalLootName(card.cleanText("productId"), card.optInt("resourceId", 0))
    }
    val count = if (amount > 0) " ×$amount" else ""
    return if (card.cleanText("kind") == "trophy") "трофей $title$count" else "$title$count"
}
