package madhouse.bot.engine.domain

/** Не крутить платные игры каждые несколько секунд, если сервер их не принял. */
class PaidAttemptGate {
    private var blockedCount = -1
    private var blockedUntil = 0L

    fun allows(count: Int): Boolean {
        if (count <= 0) return false
        if (count != blockedCount) return true
        return System.currentTimeMillis() >= blockedUntil
    }

    fun note(before: Int, after: Int) {
        if (after < before || after <= 0) {
            blockedCount = -1
            blockedUntil = 0L
            return
        }
        blockedCount = after
        blockedUntil = System.currentTimeMillis() + 60_000L
    }
}
