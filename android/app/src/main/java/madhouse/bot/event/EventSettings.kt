package madhouse.bot.event

data class EventFightSettings(
    val enabled: Boolean = false,
    val giftSpinEnabled: Boolean = false,
    /** `flakes` или `dollar`; бесплатные прокрутки всегда расходуются первыми. */
    val giftCurrency: String = "flakes",
)