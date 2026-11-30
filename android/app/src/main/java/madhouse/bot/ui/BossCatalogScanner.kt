package madhouse.bot.ui

import android.app.Application
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Общий шаблон сканов каталога (works / stash / bosses / gear): флаг + IO + reload.
 */
class BossCatalogScanner(
    private val scope: CoroutineScope,
    private val application: Application,
    private val reload: () -> Unit,
    private val onToast: (String) -> Unit,
) {
    fun run(
        flag: MutableStateFlow<Boolean>,
        announce: Boolean = true,
        job: () -> String,
    ) {
        if (flag.value) return
        flag.value = true
        scope.launch(Dispatchers.IO) {
            val line = try {
                job()
            } catch (error: Exception) {
                error.message ?: "Скан не завершился"
            }
            withContext(Dispatchers.Main) {
                reload()
                if (announce || !line.startsWith("Заначки:")) onToast(line)
                flag.value = false
            }
        }
    }
}