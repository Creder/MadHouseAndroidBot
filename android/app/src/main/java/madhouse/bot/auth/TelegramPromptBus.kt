package madhouse.bot.auth

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

data class TelegramPrompt(
    val title: String,
    val hint: String,
    val secret: Boolean = false,
    val deferred: CompletableDeferred<String?>,
)

object TelegramPromptBus {
    private val _active = MutableStateFlow<TelegramPrompt?>(null)
    val active: StateFlow<TelegramPrompt?> = _active.asStateFlow()

    suspend fun ask(title: String, hint: String, secret: Boolean = false): String? {
        val deferred = CompletableDeferred<String?>()
        withContext(Dispatchers.Main.immediate) {
            _active.value = TelegramPrompt(title, hint, secret, deferred)
        }
        return try {
            withTimeoutOrNull(300_000) { deferred.await() }
        } finally {
            withContext(Dispatchers.Main.immediate) {
                if (_active.value?.deferred === deferred) _active.value = null
            }
        }
    }

    fun submit(value: String?) {
        _active.value?.deferred?.complete(value?.trim().orEmpty().ifBlank { null })
    }

    fun cancel() {
        _active.value?.deferred?.complete(null)
        _active.value = null
    }
}