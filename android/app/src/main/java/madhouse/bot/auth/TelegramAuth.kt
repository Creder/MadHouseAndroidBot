package madhouse.bot.auth

import android.content.Context
import io.github.tdlibandroid.ktx.TdClient
import io.github.tdlibandroid.ktx.TdException
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeout
import org.drinkless.tdlib.TdApi
import java.io.File

object TelegramAuth {
    private val mutex = Mutex()
    @Volatile private var client: TdClient? = null
    @Volatile private var clientConfig: TelegramConfig? = null

    fun renew(context: Context, log: (String) -> Unit): String {
        val root = context.filesDir
        val saved = renewFromFiles(root, log)
        if (saved.isNotBlank()) return saved

        val config = loadTelegramConfig(root)
            ?: run {
                log("Нет входа в игру — в Настройках укажи Telegram или вставь ключ игры.")
                return ""
            }
        return runBlocking {
            try {
                mutex.withLock {
                    renewWithTdlib(context, config, log)
                }
            } catch (error: Throwable) {
                log("Нет ключа: ${publicError(error)}")
                ""
            }
        }
    }

    fun close() {
        client?.close()
        client = null
        clientConfig = null
    }

    private suspend fun renewWithTdlib(
        context: Context,
        config: TelegramConfig,
        log: (String) -> Unit,
    ): String {
        val tokenPath = tokenFile(context.filesDir)
        log("Подключаю Telegram (TDLib)…")
        val td = clientFor(context, config)
        waitTdlibBoot(td, log)
        ensureAuthorized(td, config, log)
        log("Открываю игру через @${config.bot}…")
        val initData = openGameInitData(td, config.bot)
        val token = exchangeInitData(initData)
        writeToken(tokenPath, token)
        log("Ключ игры обновлён")
        return token
    }

    private fun clientFor(context: Context, config: TelegramConfig): TdClient {
        val existing = client
        if (existing != null && clientConfig == config) return existing
        existing?.close()
        runCatching { System.loadLibrary("tdjni") }
        val dir = File(context.filesDir, "tdlib").absolutePath
        val td = TdClient(
            filesDir = dir,
            verbosityLevel = 1,
            apiId = config.apiId,
            apiHash = config.apiHash,
        )
        td.init()
        client = td
        clientConfig = config
        return td
    }

    private suspend fun waitTdlibBoot(td: TdClient, log: (String) -> Unit) {
        withTimeout(90_000) {
            var state: TdApi.AuthorizationState? = null
            repeat(180) {
                state = td.send(TdApi.GetAuthorizationState())
                when (state) {
                    is TdApi.AuthorizationStateReady,
                    is TdApi.AuthorizationStateWaitPhoneNumber,
                    is TdApi.AuthorizationStateWaitCode,
                    is TdApi.AuthorizationStateWaitPassword,
                    is TdApi.AuthorizationStateWaitRegistration,
                    -> return@withTimeout
                    else -> delay(500)
                }
            }
            val name = state?.javaClass?.simpleName ?: "нет ответа"
            throw IllegalStateException("TDLib завис на $name. Проверь api_id/api_hash в telegram.json.")
        }
        val state = td.send(TdApi.GetAuthorizationState())
        log(
            when (state) {
                is TdApi.AuthorizationStateReady -> "Telegram: сессия уже авторизована"
                is TdApi.AuthorizationStateWaitPhoneNumber -> "Telegram: нужен вход (код придёт в приложение)"
                else -> "Telegram: ${state.javaClass.simpleName}"
            },
        )
    }

    private suspend fun ensureAuthorized(
        td: TdClient,
        config: TelegramConfig,
        log: (String) -> Unit,
    ) {
        val state = td.send(TdApi.GetAuthorizationState())
        when (state) {
            is TdApi.AuthorizationStateReady -> return
            is TdApi.AuthorizationStateWaitPhoneNumber -> {
                val phone = config.phone
                    ?: TelegramPromptBus.ask(
                        "Телефон",
                        "Номер Telegram в международном формате, например +79990000000",
                    )
                    ?: throw IllegalStateException("вход в Telegram отменён")
                log("Отправляю код в Telegram…")
                td.send(
                    TdApi.SetAuthenticationPhoneNumber(
                        phone,
                        TdApi.PhoneNumberAuthenticationSettings(),
                    ),
                )
                waitForCode(td)
                return
            }
            is TdApi.AuthorizationStateWaitCode -> {
                waitForCode(td)
                return
            }
            is TdApi.AuthorizationStateWaitPassword -> {
                val password = TelegramPromptBus.ask(
                    "Пароль",
                    "Облачный пароль Telegram",
                    secret = true,
                ) ?: throw IllegalStateException("вход в Telegram отменён")
                td.send(TdApi.CheckAuthenticationPassword(password))
                ensureAuthorized(td, config, log)
                return
            }
            else -> throw IllegalStateException("Telegram: ${state.javaClass.simpleName}. Переустанови приложение или войди заново.")
        }
    }

    private suspend fun waitForCode(td: TdClient) {
        val code = TelegramPromptBus.ask("Код", "Код из сообщения Telegram")
            ?: throw IllegalStateException("вход в Telegram отменён")
        try {
            td.send(TdApi.CheckAuthenticationCode(code))
        } catch (error: TdException) {
            if (error.message?.contains("PASSWORD", ignoreCase = true) == true) {
                val password = TelegramPromptBus.ask(
                    "Пароль",
                    "Облачный пароль Telegram",
                    secret = true,
                ) ?: throw IllegalStateException("вход в Telegram отменён")
                td.send(TdApi.CheckAuthenticationPassword(password))
            } else {
                throw error
            }
        }
        val state = td.send(TdApi.GetAuthorizationState())
        if (state is TdApi.AuthorizationStateWaitPassword) {
            val password = TelegramPromptBus.ask(
                "Пароль",
                "Облачный пароль Telegram",
                secret = true,
            ) ?: throw IllegalStateException("вход в Telegram отменён")
            td.send(TdApi.CheckAuthenticationPassword(password))
        }
        if (td.send(TdApi.GetAuthorizationState()) !is TdApi.AuthorizationStateReady) {
            throw IllegalStateException("вход в Telegram не завершён")
        }
    }

    private suspend fun openGameInitData(td: TdClient, botName: String): String {
        val chat = td.send(TdApi.SearchPublicChat(botName))
        val botUserId = chat.id
        val openParams = TdApi.WebAppOpenParameters()
        val notes = mutableListOf<String>()

        suspend fun tryMain(label: String): String? {
            return try {
                val webApp = td.send(TdApi.GetMainWebApp(0, botUserId, "", openParams))
                val url = webApp.url?.url.orEmpty()
                if (url.isNotBlank() && gameHostMatches(url)) url else {
                    notes += "$label: открылся ${UriHost(url)}"
                    null
                }
            } catch (error: Exception) {
                notes += "$label: ${publicError(error)}"
                null
            }
        }

        tryMain("кнопка запуска")?.let { return initDataFromUrl(it) }

        try {
            td.send(
                TdApi.SendMessage(
                    chat.id,
                    null,
                    null,
                    TdApi.MessageSendOptions(),
                    null,
                    TdApi.InputMessageText(
                        TdApi.FormattedText("/start", emptyArray()),
                        null,
                        false,
                    ),
                ),
            )
        } catch (error: Exception) {
            notes += "после /start: ${publicError(error)}"
        }

        tryMain("после /start")?.let { return initDataFromUrl(it) }

        val detail = if (notes.isEmpty()) "нет ответа" else notes.joinToString("; ")
        throw IllegalStateException(
            "Не открыл игру через @$botName. $detail. " +
                "Если бот другой, укажи username в telegram.json, поле bot.",
        )
    }

    private fun UriHost(url: String): String =
        android.net.Uri.parse(url).host?.lowercase().orEmpty().ifBlank { "пустой адрес" }

    private fun publicError(error: Throwable): String {
        val text = error.message?.replace(Regex("\\s+"), " ")?.trim().orEmpty()
        if (text.contains("tgWebAppData", ignoreCase = true) ||
            text.contains("hash=", ignoreCase = true) ||
            text.contains("accessToken", ignoreCase = true)
        ) {
            return error.javaClass.simpleName
        }
        if (text.length > 180) return text.take(180) + "…"
        return text.ifBlank { error.javaClass.simpleName }
    }
}