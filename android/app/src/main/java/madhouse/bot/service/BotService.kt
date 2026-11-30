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
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import madhouse.bot.R
import madhouse.bot.engine.BotEngine
import madhouse.bot.engine.EngineRuntime

/**
 * Keeps the process awake while the screen is off.
 * The boss loop will run on this service; the activity is only the window.
 */
class BotService : Service() {
    private var wakeLock: PowerManager.WakeLock? = null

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
        BotEngine.stop(this)
        releaseWakeLock()
        _running.value = false
        super.onDestroy()
    }

    private fun startHeld() {
        try {
            createChannel()
            startForeground(
                NOTIFICATION_ID,
                notification(),
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE,
            )
            acquireWakeLock()
            _running.value = true
            EngineRuntime.bridge.postLog("Main", "Фоновая служба активна, запускаю движок…")
            Thread({ BotEngine.start(applicationContext) }, "madhouse-service-start").start()
        } catch (error: Throwable) {
            EngineRuntime.bridge.postLog("Main", "Служба не поднялась: ${error.message ?: error.javaClass.simpleName}")
            _running.value = false
            stopSelf()
        }
    }

    private fun stopHeld() {
        BotEngine.stop(this)
        releaseWakeLock()
        _running.value = false
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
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

    private fun notification(): Notification {
        val stop = PendingIntent.getService(
            this,
            1,
            Intent(this, BotService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_bot)
            .setContentTitle(getString(R.string.notification_title))
            .setContentText(getString(R.string.notification_text))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(Notification.CATEGORY_SERVICE)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .addAction(0, getString(R.string.notification_stop), stop)
            .build()
    }

    private fun createChannel() {
        val manager = getSystemService(NotificationManager::class.java)
        val channel = NotificationChannel(
            CHANNEL_ID,
            getString(R.string.channel_running),
            NotificationManager.IMPORTANCE_LOW,
        )
        channel.setShowBadge(false)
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
        private const val CHANNEL_ID = "madhouse-running"
        private const val NOTIFICATION_ID = 16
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
