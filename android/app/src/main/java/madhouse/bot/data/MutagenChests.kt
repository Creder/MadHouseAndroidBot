package madhouse.bot.data

data class ChestOrnamentPiece(
    val zoneId: Int,
    val owned: Boolean,
)

data class MutagenChestCard(
    val type: String,
    val name: String,
    val quantity: Int,
    val slotUnlocked: Boolean,
    val unlockCostDollar: Int,
    val openDurationSeconds: Int,
    val readyAtUtc: String?,
    val serverReady: Boolean,
    val ornaments: List<ChestOrnamentPiece>,
) {
    val ornamentTotal: Int get() = ornaments.size
    val ornamentOwned: Int get() = ornaments.count { it.owned }
}

fun chestReadyAtMillis(value: String?): Long? {
    if (value.isNullOrBlank()) return null
    return try {
        java.time.OffsetDateTime.parse(value.replace("Z", "+00:00")).toInstant().toEpochMilli()
    } catch (_: Exception) {
        null
    }
}

fun formatChestDuration(seconds: Int): String {
    val safe = seconds.coerceAtLeast(0)
    val hours = safe / 3600
    val minutes = (safe % 3600) / 60
    return when {
        hours > 0 && minutes > 0 -> "${hours}ч ${minutes}м"
        hours > 0 -> "${hours}ч"
        minutes > 0 -> "${minutes}м"
        else -> "${safe}с"
    }
}

fun formatChestRemain(millis: Long): String {
    val total = (millis / 1000).coerceAtLeast(0)
    val hours = total / 3600
    val minutes = (total % 3600) / 60
    val seconds = total % 60
    return if (hours > 0) "${hours}ч %02dм".format(minutes) else "${minutes}м %02dс".format(seconds)
}

fun MutagenChestCard.statusLine(nowMillis: Long): String {
    val readyAt = chestReadyAtMillis(readyAtUtc)
    val waiting = if (quantity > 0) " · в запасе $quantity" else ""
    if (serverReady || (readyAt != null && readyAt <= nowMillis)) {
        return "можно забрать$waiting"
    }
    if (readyAt != null && readyAt > nowMillis) {
        return "открывается, осталось ${formatChestRemain(readyAt - nowMillis)}$waiting"
    }
    if (!slotUnlocked) {
        val cost = if (unlockCostDollar > 0) ", $unlockCostDollar баксов" else ""
        return "слот закрыт$cost"
    }
    if (quantity > 0) return "в запасе $quantity"
    return "нет ящиков"
}
