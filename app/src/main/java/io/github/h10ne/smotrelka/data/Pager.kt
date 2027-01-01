package io.github.h10ne.smotrelka.data

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** @property total Сколько элементов всего, null, если сайт не сообщил */
data class Page<T>(val items: List<T>, val next: String?, val total: Long? = null)

/** Список с подгрузкой. Все методы вызываются из главного потока */
class Pager<T>(
    private val scope: CoroutineScope,
    private val key: (T) -> Any,
    private val load: suspend (String?) -> Page<T>,
) {
    val items = mutableStateListOf<T>()
    var loading by mutableStateOf(false)
        private set
    var refreshing by mutableStateOf(false)
        private set

    /** Текст последней ошибки для пользователя */
    var error by mutableStateOf<String?>(null)
        private set
    val failed get() = error != null
    var ended by mutableStateOf(false)
        private set

    var total by mutableStateOf<Long?>(null)
        private set

    private var next: String? = null
    private val seen = HashSet<Any>()
    private var job: Job? = null

    val isEmpty get() = ended && items.isEmpty()

    fun loadMore() {
        if (!loading && !ended) start(reset = false)
    }

    fun refresh() {
        job?.cancel()
        refreshing = items.isNotEmpty()
        start(reset = true)
    }

    fun remove(item: T) {
        if (items.remove(item)) total = total?.minus(1)
    }

    /** Забывает всё загруженное */
    fun reset() {
        job?.cancel()
        items.clear()
        seen.clear()
        next = null
        total = null
        error = null
        ended = false
        loading = false
        refreshing = false
    }

    private fun start(reset: Boolean) {
        loading = true
        error = null
        job = scope.launch {
            try {
                val page = load(if (reset) null else next)
                if (reset) {
                    items.clear()
                    seen.clear()
                }
                // Лента между страницами может сдвинуться и прислать видео повторно
                items += page.items.filter { seen.add(key(it)) }
                next = page.next
                total = page.total
                ended = page.next == null
            } catch (e: IOException) {
                error = e.userMessage
            }
            // При отмене сюда не доходим: флагами уже владеет новая загрузка
            loading = false
            refreshing = false
        }
    }
}
