package madhouse.bot.engine.realtime

import java.util.concurrent.atomic.AtomicReference

/** Server clock from hub `serverTimeUtc` / HTTP battle snapshots. */
object ServerClock {
    private data class Sample(val serverAt: Long, val localAt: Long)

    private val sample = AtomicReference<Sample?>(null)

    fun note(serverUtc: Long?, localUtc: Long = System.currentTimeMillis()) {
        if (serverUtc == null || serverUtc <= 0L) return
        sample.set(Sample(serverUtc, localUtc))
    }

    fun now(localUtc: Long = System.currentTimeMillis()): Long {
        val seen = sample.get() ?: return localUtc
        return seen.serverAt + (localUtc - seen.localAt)
    }

    fun clear() {
        sample.set(null)
    }
}
