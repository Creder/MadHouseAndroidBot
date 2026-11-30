package madhouse.bot.data

data class TelegramFields(
    val apiId: String = "",
    val apiHash: String = "",
    val phone: String = "",
    val bot: String = "imadhouse_bot",
)

data class SetupSnapshot(
    val telegram: TelegramFields = TelegramFields(),
    val telegramReady: Boolean = false,
    val hasToken: Boolean = false,
    val hasInitData: Boolean = false,
    val hasConfig: Boolean = false,
    val hasDatabase: Boolean = false,
    val bossCount: Int = 0,
    val canAuthenticate: Boolean = false,
)