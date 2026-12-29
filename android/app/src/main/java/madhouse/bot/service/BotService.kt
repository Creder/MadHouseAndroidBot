package madhouse.bot.service

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import madhouse.bot.MainActivity
import madhouse.bot.R
import madhouse.bot.engine.BotEngine
import madhouse.bot.engine.EngineRuntime

/**
 * Keeps the process awake while the screen is off.
 * The boss loop will run on this service; the activity is only the window.
 */
class BotService : Service() {
    private var wakeLock: PowerManager.WakeLock? = null
    private var dropNoteSeq = 0
    private var held = false
    private var lastNoteKey: String? = null
    private val jobs = SupervisorJob()
    private val scope = CoroutineScope(jobs + Dispatchers.Main.immediate)
    private var statusWatch: Job? = null
    private val uniqueDropListener: (String) -> Unit = { line -> notifyUniqueDrop(line) }
    private val statusAlertListener: (String, String) -> Unit = { title, text -> notifyStatus(title, text) }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            BotEngine.stop(this)
            persistRunning(false)
            stopHeld()
            return START_NOT_STICKY
        }
        val shouldRun = intent?.action == ACTION_START || readRunning()
        if (!shouldRun) {
            stopHeld()
            return START_NOT_STICKY
        }
        startHeld()
        persistRunning(true)
        return START_STICKY
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        if (readRunning()) {
            val restart = Intent(this, BotService::class.java).setAction(ACTION_START)
            startForegroundService(restart)
        }
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        statusWatch?.cancel()
        EngineRuntime.bridge.removeUniqueDropListener(uniqueDropListener)
        EngineRuntime.bridge.removeAlertListener(statusAlertListener)
        BotEngine.stop(this)
        releaseWakeLock()
        _running.value = false
        jobs.cancel()
        super.onDestroy()
    }

    private fun startHeld() {
        try {
            createChannel()
            createFightChannel()
            createDropChannel()
            createStatusChannel()
            pushHeldNotification(statusLine())
            EngineRuntime.bridge.addUniqueDropListener(uniqueDropListener)
            EngineRuntime.bridge.addAlertListener(statusAlertListener)
            watchStatus()
            if (held) return
            held = true
            acquireWakeLock()
            _running.value = true
            EngineRuntime.bridge.postLog("Main", "Фоновая служба активна, запускаю движок…")
            Thread({ BotEngine.start(applicationContext) }, "madhouse-service-start").start()
        } catch (error: Throwable) {
            EngineRuntime.bridge.removeUniqueDropListener(uniqueDropListener)
            EngineRuntime.bridge.removeAlertListener(statusAlertListener)
            statusWatch?.cancel()
            EngineRuntime.bridge.postLog("Main", "Служба не поднялась: ${error.message ?: error.javaClass.simpleName}")
            _running.value = false
            held = false
            stopSelf()
        }
    }

    private fun stopHeld() {
        held = false
        lastNoteKey = null
        statusWatch?.cancel()
        statusWatch = null
        EngineRuntime.bridge.removeUniqueDropListener(uniqueDropListener)
        EngineRuntime.bridge.removeAlertListener(statusAlertListener)
        BotEngine.stop(this)
        releaseWakeLock()
        _running.value = false
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun watchStatus() {
        if (statusWatch?.isActive == true) return
        statusWatch = scope.launch {
            combine(
                EngineRuntime.bridge.activity,
                EngineRuntime.bridge.engineRunning,
                EngineRuntime.hospital.fightNotify,
                EngineRuntime.hospital.activity,
                EngineRuntime.event.fightNotify,
            ) { activity, engineRunning, _, _, _ -> statusLine(engineRunning, activity) }
                .collect { line -> pushHeldNotification(line) }
        }
    }

    @SuppressLint("WakelockTimeout")
    private fun acquireWakeLock() {
        if (wakeLock?.isHeld == true) return
        val manager = getSystemService(POWER_SERVICE) as PowerManager
        wakeLock = manager.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "madhouse:boss-queue").apply {
            setReferenceCounted(false)
            acquire()
        }
    }

    private fun releaseWakeLock() {
        val lock = wakeLock ?: return
        if (lock.isHeld) lock.release()
        wakeLock = null
    }

    private fun pushHeldNotification(line: String) {
        if (line == lastNoteKey) return
        lastNoteKey = line
        startForeground(
            NOTIFICATION_ID,
            notification(line),
            ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE,
        )
    }

    private fun notification(line: String): Notification {
        return NotificationCompat.Builder(this, FIGHT_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_bot)
            .setContentTitle(getString(R.string.app_name))
            .setContentText(line)
            .setStyle(NotificationCompat.BigTextStyle().bigText(line))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setShowWhen(false)
            .setCategory(Notification.CATEGORY_STATUS)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setContentIntent(openAppIntent())
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
    }

    private fun statusLine(
        engineRunning: Boolean = EngineRuntime.bridge.engineRunning.value,
        activity: String = EngineRuntime.bridge.activity.value,
    ): String {
        val detail = activity.trim()
        val main = when {
            engineRunning && detail.isNotBlank() && detail != "Стоит" -> detail
            engineRunning -> "Работает"
            else -> "Служба включена"
        }
        val hospital = EngineRuntime.hospital.statusLine()
        val event = EngineRuntime.event.statusLine()
        var line = main
        if (hospital.isNotBlank()) line = "$line\n$hospital"
        if (event.isNotBlank()) line = "$line\n$event"
        return line
    }

    private fun notifyStatus(title: String, text: String) {
        if (title.isBlank()) return
        createStatusChannel()
        val body = text.ifBlank { title }
        val note = NotificationCompat.Builder(this, STATUS_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_bot)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setAutoCancel(true)
            .setOnlyAlertOnce(true)
            .setCategory(Notification.CATEGORY_STATUS)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setContentIntent(openAppIntent())
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .build()
        val id = if (title == getString(R.string.notification_queue_empty)) {
            QUEUE_NOTIFICATION_ID
        } else {
            HALT_NOTIFICATION_ID
        }
        getSystemService(NotificationManager::class.java).notify(id, note)
    }

    private fun notifyUniqueDrop(line: String) {
        if (line.isBlank()) return
        createDropChannel()
        val note = NotificationCompat.Builder(this, DROP_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_bot)
            .setContentTitle(getString(R.string.notification_unique_drop))
            .setContentText(line)
            .setStyle(NotificationCompat.BigTextStyle().bigText(line))
            .setAutoCancel(true)
            .setCategory(Notification.CATEGORY_STATUS)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setContentIntent(openAppIntent())
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .build()
        dropNoteSeq += 1
        getSystemService(NotificationManager::class.java)
            .notify(DROP_NOTIFICATION_BASE + (dropNoteSeq % 20), note)
    }

    private fun openAppIntent(): PendingIntent =
        PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

    private fun createChannel() {
        val manager = getSystemService(NotificationManager::class.java)
        manager.deleteNotificationChannel("madhouse-running")
        val channel = NotificationChannel(
            CHANNEL_ID,
            getString(R.string.channel_running),
            NotificationManager.IMPORTANCE_MIN,
        )
        channel.setShowBadge(false)
        channel.setSound(null, null)
        channel.enableVibration(false)
        channel.enableLights(false)
        channel.lockscreenVisibility = Notification.VISIBILITY_SECRET
        manager.createNotificationChannel(channel)
    }

    private fun createFightChannel() {
        val manager = getSystemService(NotificationManager::class.java)
        val channel = NotificationChannel(
            FIGHT_CHANNEL_ID,
            getString(R.string.channel_fight),
            NotificationManager.IMPORTANCE_LOW,
        )
        channel.setShowBadge(false)
        channel.setSound(null, null)
        channel.enableVibration(false)
        channel.enableLights(false)
        manager.createNotificationChannel(channel)
    }

    private fun createStatusChannel() {
        val manager = getSystemService(NotificationManager::class.java)
        val channel = NotificationChannel(
            STATUS_CHANNEL_ID,
            getString(R.string.channel_status),
            NotificationManager.IMPORTANCE_DEFAULT,
        )
        channel.setShowBadge(true)
        manager.createNotificationChannel(channel)
    }

    private fun createDropChannel() {
        val manager = getSystemService(NotificationManager::class.java)
        val channel = NotificationChannel(
            DROP_CHANNEL_ID,
            getString(R.string.channel_drops),
            NotificationManager.IMPORTANCE_DEFAULT,
        )
        channel.setShowBadge(true)
        manager.createNotificationChannel(channel)
    }

    private fun persistRunning(running: Boolean) {
        getSharedPreferences(PREFS, MODE_PRIVATE).edit().putBoolean(KEY_RUNNING, running).apply()
    }

    private fun readRunning(): Boolean =
        getSharedPreferences(PREFS, MODE_PRIVATE).getBoolean(KEY_RUNNING, false)

    companion object {
        const val ACTION_START = "madhouse.bot.START"
        const val ACTION_STOP = "madhouse.bot.STOP"
        private const val CHANNEL_ID = "madhouse-running-silent"
        private const val FIGHT_CHANNEL_ID = "madhouse-fight"
        private const val DROP_CHANNEL_ID = "madhouse-unique-drops"
        private const val STATUS_CHANNEL_ID = "madhouse-status"
        private const val NOTIFICATION_ID = 16
        private const val QUEUE_NOTIFICATION_ID = 61
        private const val HALT_NOTIFICATION_ID = 62
        private const val DROP_NOTIFICATION_BASE = 80
        private const val PREFS = "madhouse"
        private const val KEY_RUNNING = "running"

        private val _running = MutableStateFlow(false)
        val running: StateFlow<Boolean> = _running

        fun start(context: Context) {
            val intent = Intent(context, BotService::class.java).setAction(ACTION_START)
            try {
                context.startForegroundService(intent)
            } catch (error: Throwable) {
                EngineRuntime.bridge.postLog(
                    "Main",
                    "Не удалось запустить службу: ${error.message ?: error.javaClass.simpleName}. " +
                        "Нажми Старт ещё раз, не уходя с экрана приложения.",
                )
            }
        }

        fun stop(context: Context) {
            val intent = Intent(context, BotService::class.java).setAction(ACTION_STOP)
            context.startService(intent)
        }
    }
}
