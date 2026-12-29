package madhouse.bot.engine

import android.os.Handler
import android.os.Looper
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import madhouse.bot.data.BattleParticipant
import madhouse.bot.data.BattleSnapshot
import madhouse.bot.data.CasinoCombo
import madhouse.bot.event.EventSnapshot
import madhouse.bot.data.HospitalBossCatalog
import madhouse.bot.data.HospitalSnapshot
import madhouse.bot.data.HospitalUpgradeCatalog
import madhouse.bot.data.MutagenChestCard
import madhouse.bot.data.applyLeaderboardDamage
import madhouse.bot.data.applySelfBattleStats
import madhouse.bot.data.mergeBattleParticipants
import madhouse.bot.data.parseDiceCombos
import madhouse.bot.data.parsePokerCombos
import madhouse.bot.data.PvpEnergy
import madhouse.bot.data.toBattleParticipants
import madhouse.bot.engine.domain.PlayerCard
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.concurrent.CopyOnWriteArrayList

/**
 * Единая точка mutable-состояния движка и моста к UI (вместо разрозненных `object`).
 */
object EngineRuntime {
    val bridge = UiBridge()
    val player = PlayerState()
    val combat = CombatState()
    val chests = ChestState()
    val casino = CasinoState()
    val hospital = HospitalState()
    val event = EventState()
    val battlePanel = BattlePanelState()

    fun onEngineStarting() {
        bridge.clearHaltAlert()
        bridge.clearSessionDrops()
        bridge.clearHospitalDrops()
        hospital.clearFight()
        hospital.clearSessionKills()
        event.clearFight()
        event.clearSessionKills()
        bridge.clearSessionKills()
        bridge.postActivity("Запуск…")
    }

    fun onEngineStopped() {
        battlePanel.clear()
        hospital.clearFight()
        hospital.postActivity("")
        event.clearFight()
        bridge.postRunning(false)
        bridge.postActivity("Стоит")
    }

    class UiBridge {
        private val main = Handler(Looper.getMainLooper())
        private val _logs = MutableStateFlow<List<Pair<LogChannel, String>>>(emptyList())
        private val _battle = MutableStateFlow(BattleSnapshot())
        private val _engineRunning = MutableStateFlow(false)
        private val _sessionDrops = MutableStateFlow<List<String>>(emptyList())
        private val _hospitalDrops = MutableStateFlow<List<String>>(emptyList())
        private val _sessionKills = MutableStateFlow<Map<Int, Int>>(emptyMap())
        private val _dropsChanged = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
        private val _activity = MutableStateFlow("Стоит")
        private val uniqueDropListeners = CopyOnWriteArrayList<(String) -> Unit>()
        private val alertListeners = CopyOnWriteArrayList<(String, String) -> Unit>()
        @Volatile
        private var haltAlerted = false

        var formatter: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")

        val logs: StateFlow<List<Pair<LogChannel, String>>> = _logs.asStateFlow()
        val battle: StateFlow<BattleSnapshot> = _battle.asStateFlow()
        val engineRunning: StateFlow<Boolean> = _engineRunning.asStateFlow()
        val sessionDrops: StateFlow<List<String>> = _sessionDrops.asStateFlow()
        val hospitalDrops: StateFlow<List<String>> = _hospitalDrops.asStateFlow()
        val sessionKills: StateFlow<Map<Int, Int>> = _sessionKills.asStateFlow()
        val activity: StateFlow<String> = _activity.asStateFlow()
        val dropsChanged: SharedFlow<Unit> = _dropsChanged.asSharedFlow()

        fun postLog(channel: LogChannel, line: String) {
            val fullLog = "[" + LocalDateTime.now().format(formatter) + "] " + line
            val append = {
                _logs.value = (_logs.value + (channel to fullLog)).takeLast(400)
            }
            if (Looper.myLooper() == Looper.getMainLooper()) append() else main.post(append)
        }

        fun postLog(channel: String, line: String) {
            val resolved = LogChannel.entries.find { it.name == channel } ?: LogChannel.Main
            postLog(resolved, line)
        }

        fun postBattle(snapshot: BattleSnapshot) {
            val set = { _battle.value = snapshot }
            if (Looper.myLooper() == Looper.getMainLooper()) set() else main.post(set)
        }

        fun postRunning(running: Boolean) {
            val set = { _engineRunning.value = running }
            if (Looper.myLooper() == Looper.getMainLooper()) set() else main.post(set)
        }

        fun postDropsChanged() {
            val emit = {
                _dropsChanged.tryEmit(Unit)
                Unit
            }
            if (Looper.myLooper() == Looper.getMainLooper()) emit() else main.post(emit)
        }

        fun postActivity(text: String) {
            val trimmed = text.trim()
            val set = { _activity.value = trimmed.ifBlank { if (_engineRunning.value) "Работает" else "Стоит" } }
            if (Looper.myLooper() == Looper.getMainLooper()) set() else main.post(set)
        }

        fun addUniqueDropListener(listener: (String) -> Unit) {
            uniqueDropListeners.addIfAbsent(listener)
        }

        fun removeUniqueDropListener(listener: (String) -> Unit) {
            uniqueDropListeners.remove(listener)
        }

        fun addAlertListener(listener: (String, String) -> Unit) {
            alertListeners.addIfAbsent(listener)
        }

        fun removeAlertListener(listener: (String, String) -> Unit) {
            alertListeners.remove(listener)
        }

        fun postUniqueDropAlert(line: String) {
            if (line.isBlank()) return
            val notify = { uniqueDropListeners.forEach { it(line) } }
            if (Looper.myLooper() == Looper.getMainLooper()) notify() else main.post(notify)
        }

        fun postAlert(title: String, text: String) {
            val heading = title.trim()
            val body = text.trim()
            if (heading.isBlank()) return
            val notify = { alertListeners.forEach { it(heading, body) } }
            if (Looper.myLooper() == Looper.getMainLooper()) notify() else main.post(notify)
        }

        fun postHaltAlert(reason: String) {
            if (haltAlerted) return
            haltAlerted = true
            postAlert("Бот встал", reason.trim().ifBlank { "Цикл боссов завершён" })
        }

        fun clearHaltAlert() {
            haltAlerted = false
        }

        fun clearSessionDrops() {
            val clear = { _sessionDrops.value = emptyList() }
            if (Looper.myLooper() == Looper.getMainLooper()) clear() else main.post(clear)
        }

        fun clearSessionKills() {
            val clear = { _sessionKills.value = emptyMap() }
            if (Looper.myLooper() == Looper.getMainLooper()) clear() else main.post(clear)
        }

        fun addSessionKill(bossId: Int) {
            if (bossId <= 0) return
            val add = {
                val current = _sessionKills.value
                _sessionKills.value = current + (bossId to ((current[bossId] ?: 0) + 1))
            }
            if (Looper.myLooper() == Looper.getMainLooper()) add() else main.post(add)
        }

        fun clearHospitalDrops() {
            val clear = { _hospitalDrops.value = emptyList() }
            if (Looper.myLooper() == Looper.getMainLooper()) clear() else main.post(clear)
        }

        fun postHospitalDrop(line: String) {
            if (line.isBlank()) return
            val stamp = "[" + LocalDateTime.now().format(formatter) + "] " + line
            val append = { _hospitalDrops.value = (_hospitalDrops.value + stamp).takeLast(500) }
            if (Looper.myLooper() == Looper.getMainLooper()) append() else main.post(append)
        }

        fun postSessionDrop(line: String) {
            val stamp = "[" + LocalDateTime.now().format(formatter) + "] " + line
            val append = {
                _sessionDrops.value = (_sessionDrops.value + stamp).takeLast(500)
                _logs.value = (_logs.value + (LogChannel.Drop to stamp)).takeLast(400)
            }
            if (Looper.myLooper() == Looper.getMainLooper()) append() else main.post(append)
        }
    }

    class PlayerState {
        private val _card = MutableStateFlow(PlayerCard())
        val card: StateFlow<PlayerCard> = _card.asStateFlow()

        fun publish(next: PlayerCard) {
            synchronized(this) {
                val prev = _card.value
                _card.value = next.copy(
                    level = next.level ?: prev.level,
                    currentExp = next.currentExp ?: prev.currentExp,
                    expToNext = next.expToNext ?: prev.expToNext,
                    nickname = next.nickname.ifBlank { prev.nickname },
                    energy = next.energy ?: prev.energy,
                    energyMax = next.energyMax ?: prev.energyMax,
                    gold = next.gold ?: prev.gold,
                    pills = next.pills ?: prev.pills,
                    bucks = next.bucks ?: prev.bucks,
                    combatRating = next.combatRating ?: prev.combatRating,
                    stats = next.stats.ifEmpty { prev.stats },
                )
            }
        }

        fun noteCombatRating(value: Long) {
            if (value <= 0) return
            synchronized(this) {
                _card.value = _card.value.copy(combatRating = value, message = null)
            }
        }

        fun noteFight(payload: JSONObject) {
            val exp = payload.optJSONObject("exp")
            val wallet = payload.optJSONObject("wallet")
                ?: payload.optJSONObject("reward")?.optJSONObject("wallet")
            synchronized(this) {
                val cur = _card.value
                _card.value = cur.copy(
                    level = exp?.long("level") ?: cur.level,
                    currentExp = exp?.long("currentExp") ?: cur.currentExp,
                    expToNext = exp?.long("expToNextLevel") ?: cur.expToNext,
                    gold = wallet?.long("gold") ?: cur.gold,
                    pills = wallet?.long("pills") ?: cur.pills,
                    bucks = wallet?.long("dollar") ?: cur.bucks,
                    message = null,
                )
            }
        }

        fun noteLevel(level: Long) {
            if (level <= 0) return
            synchronized(this) {
                val cur = _card.value
                if (cur.level != null && cur.level >= level) return
                _card.value = cur.copy(level = level, message = null)
            }
        }

        private fun JSONObject.long(key: String): Long? {
            if (!has(key) || isNull(key)) return null
            return when (val value = opt(key)) {
                is Int -> value.toLong()
                is Long -> value
                is Double -> value.toLong()
                is String -> value.toLongOrNull()
                else -> null
            }
        }
    }

    class CasinoState {
        private val _dice = MutableStateFlow<List<CasinoCombo>>(emptyList())
        private val _poker = MutableStateFlow<List<CasinoCombo>>(emptyList())
        private val _chipPrice = MutableStateFlow<Int?>(null)
        val diceRewards: StateFlow<List<CasinoCombo>> = _dice.asStateFlow()
        val pokerRewards: StateFlow<List<CasinoCombo>> = _poker.asStateFlow()
        val chipPrice: StateFlow<Int?> = _chipPrice.asStateFlow()

        fun publishDice(hub: JSONObject) {
            val combos = parseDiceCombos(hub)
            if (combos.isNotEmpty()) _dice.value = combos
            if (hub.optJSONObject("wallet") != null) EngineRuntime.player.noteFight(hub)
        }

        fun publishPoker(hub: JSONObject) {
            val combos = parsePokerCombos(hub)
            if (combos.isNotEmpty()) _poker.value = combos
            val price = hub.optJSONObject("chipPurchase")?.optInt("unitPriceDollar", 0) ?: 0
            if (price > 0) _chipPrice.value = price
            if (hub.optJSONObject("wallet") != null) EngineRuntime.player.noteFight(hub)
        }
    }

    class EventState {
        private val _snapshot = MutableStateFlow(EventSnapshot())
        val snapshot: StateFlow<EventSnapshot> = _snapshot.asStateFlow()
        private val _sessionKills = MutableStateFlow(0)
        val sessionKills: StateFlow<Int> = _sessionKills.asStateFlow()
        private val _fightStatus = MutableStateFlow("")
        val fightStatus: StateFlow<String> = _fightStatus.asStateFlow()
        private val _fightNotify = MutableStateFlow("")
        val fightNotify: StateFlow<String> = _fightNotify.asStateFlow()

        fun publish(next: EventSnapshot) {
            _snapshot.value = next
        }

        fun publishFight(text: String, notify: String = text) {
            _fightStatus.value = text.trim()
            _fightNotify.value = notify.trim()
        }

        fun clearFight() {
            _fightStatus.value = ""
            _fightNotify.value = ""
        }

        fun clearSessionKills() {
            _sessionKills.value = 0
        }

        fun addSessionKill() {
            _sessionKills.value = _sessionKills.value + 1
        }

        fun statusLine(): String = _fightNotify.value.trim()
    }

    class HospitalState {
        private val _snapshot = MutableStateFlow(HospitalSnapshot())
        val snapshot: StateFlow<HospitalSnapshot> = _snapshot.asStateFlow()
        private val _bosses = MutableStateFlow(HospitalBossCatalog())
        val bosses: StateFlow<HospitalBossCatalog> = _bosses.asStateFlow()
        private val _catalog = MutableStateFlow(HospitalUpgradeCatalog())
        val catalog: StateFlow<HospitalUpgradeCatalog> = _catalog.asStateFlow()
        private val _sessionKills = MutableStateFlow<Map<Int, Int>>(emptyMap())
        val sessionKills: StateFlow<Map<Int, Int>> = _sessionKills.asStateFlow()
        private val _activity = MutableStateFlow("")
        val activity: StateFlow<String> = _activity.asStateFlow()
        private val _fightNotify = MutableStateFlow("")
        val fightNotify: StateFlow<String> = _fightNotify.asStateFlow()

        fun publish(next: HospitalSnapshot) {
            _snapshot.value = next
        }

        fun publishBosses(next: HospitalBossCatalog) {
            _bosses.value = next
        }

        fun publishCatalog(next: HospitalUpgradeCatalog) {
            _catalog.value = next
        }

        private val _fightStatus = MutableStateFlow("")
        val fightStatus: StateFlow<String> = _fightStatus.asStateFlow()

        fun publishFight(text: String, notify: String = text) {
            _fightStatus.value = text.trim()
            _fightNotify.value = notify.trim()
        }

        fun clearFight() {
            _fightStatus.value = ""
            _fightNotify.value = ""
            if (_activity.value.startsWith("Лечебница · бой")) _activity.value = ""
        }

        fun postActivity(text: String) {
            _activity.value = text.trim()
        }

        fun clearSessionKills() {
            _sessionKills.value = emptyMap()
        }

        fun addSessionKill(bossId: Int) {
            if (bossId <= 0) return
            val current = _sessionKills.value
            _sessionKills.value = current + (bossId to ((current[bossId] ?: 0) + 1))
        }

        fun statusLine(): String {
            val fight = _fightNotify.value.trim()
            if (fight.isNotBlank()) return fight
            return _activity.value.trim()
        }
    }

    class ChestState {
        private val _cards = MutableStateFlow<List<MutagenChestCard>>(emptyList())
        val cards: StateFlow<List<MutagenChestCard>> = _cards.asStateFlow()

        fun publish(next: List<MutagenChestCard>) {
            _cards.value = next
        }
    }

    class CombatState {
        private val _pvpEnergy = MutableStateFlow<PvpEnergy?>(null)
        val pvpEnergy: StateFlow<PvpEnergy?> = _pvpEnergy.asStateFlow()

        fun noteCombatHub(hub: JSONObject) {
            val block = hub.optJSONObject("energy") ?: return
            val max = block.optInt("max", 0)
            if (max <= 0) return
            val current = block.optInt("current", 0).coerceAtLeast(0)
            _pvpEnergy.value = PvpEnergy(current = current, max = max)
        }
    }

    class BattlePanelState {
        private var bossName: String? = null
        private var bossHealth: Int? = null
        private var bossMaxHealth: Int? = null
        private var elapsedLabel: String? = null
        private var participants: List<BattleParticipant> = emptyList()

        fun show(
            name: String?,
            nextHp: Int?,
            nextMax: Int?,
            roster: JSONArray?,
            elapsed: String? = null,
            selfHealth: Int? = null,
            selfDamage: Int? = null,
            selfPlayerId: Int? = null,
            leaderboard: JSONArray? = null,
            leaderPlayerId: Long? = null,
        ) {
            if (!name.isNullOrBlank() && name != "—") bossName = name
            if (nextHp != null) bossHealth = nextHp
            if (nextMax != null) bossMaxHealth = nextMax
            if (elapsed != null) elapsedLabel = elapsed
            val fresh = roster?.toBattleParticipants().orEmpty()
            if (fresh.isNotEmpty()) {
                participants = mergeBattleParticipants(participants, fresh)
            }
            participants = applyLeaderboardDamage(
                participants,
                leaderboard,
                leaderPlayerId,
            )
            val nick = EngineRuntime.player.card.value.nickname
            participants = applySelfBattleStats(
                participants,
                selfHealth,
                selfDamage,
                selfPlayerId,
                nick,
            )
            publish()
        }

        fun clear() {
            bossName = null
            bossHealth = null
            bossMaxHealth = null
            elapsedLabel = null
            participants = emptyList()
            EngineRuntime.bridge.postBattle(BattleSnapshot())
        }

        private fun publish() {
            EngineRuntime.bridge.postBattle(
                BattleSnapshot(
                    bossName = bossName,
                    bossHealth = bossHealth,
                    bossMaxHealth = bossMaxHealth,
                    elapsedLabel = elapsedLabel,
                    participants = participants,
                ),
            )
        }
    }
}