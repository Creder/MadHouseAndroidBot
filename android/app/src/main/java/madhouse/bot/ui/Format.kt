package madhouse.bot.ui

fun fmtCount(value: Long?): String {
    if (value == null) return "—"
    val negative = value < 0
    val digits = kotlin.math.abs(value).toString()
    val grouped = digits.reversed().chunked(3).joinToString(" ").reversed()
    return if (negative) "-$grouped" else grouped
}