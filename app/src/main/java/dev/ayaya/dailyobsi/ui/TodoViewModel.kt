package dev.ayaya.dailyobsi.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.nextcloud.android.sso.model.SingleSignOnAccount
import dev.ayaya.dailyobsi.todo.NextcloudTodoClient
import dev.ayaya.dailyobsi.todo.TodoCache
import dev.ayaya.dailyobsi.todo.TodoDay
import dev.ayaya.dailyobsi.todo.TodoEdits
import dev.ayaya.dailyobsi.todo.TodoException
import dev.ayaya.dailyobsi.todo.TodoMove
import dev.ayaya.dailyobsi.todo.TodoItem
import dev.ayaya.dailyobsi.todo.TodoSlot
import dev.ayaya.dailyobsi.todo.TodoSource
import dev.ayaya.dailyobsi.todo.inOrder
import dev.ayaya.dailyobsi.todo.parseTodoDay
import dev.ayaya.dailyobsi.todo.reorderedIds
import dev.ayaya.dailyobsi.todo.todoBlock
import dev.ayaya.dailyobsi.todo.todoNeedsReload
import dev.ayaya.dailyobsi.todo.withCompleted
import dev.ayaya.dailyobsi.todo.withInserted
import dev.ayaya.dailyobsi.widget.refreshTodoWidgets
import dev.ayaya.dailyobsi.widget.scheduleTodoWidgetSync
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

data class TodoUiState(
    val accountName: String? = null,
    /** The date the open note asked for (the cache key); the server's day may differ, see [todoRetryDate]. */
    val requestedDate: String? = null,
    val day: TodoDay? = null,
    /** [day] came from the server in this session, not from the cache. */
    val fresh: Boolean = false,
    val loading: Boolean = false,
    /** A pull-to-refresh is running; the indicator only springs back when this goes true -> false. */
    val refreshing: Boolean = false,
    /** Nextcloud couldn't be reached; [day] (if any) is the cached copy fetched at [cachedAt]. */
    val offline: Boolean = false,
    val cachedAt: Long? = null,
    val message: String? = null,
    val failedTask: Long? = null,
    /** The last delete or postpone, offered for a few seconds so it can be undone. */
    val undo: TodoUndo? = null,
) {
    val connected: Boolean get() = accountName != null
    val canEdit: Boolean get() = day?.editable == true && fresh && !offline
}

/** "Deleted …" / "… comes back tomorrow", with the server's trash id that Undo restores. */
data class TodoUndo(val trash: Long, val message: String)

/**
 * The Nextcloud Daily Todo tab. Independent of the note: it follows the
 * note's date, but its data lives on the server (docs/nextcloud-daily-todo.md).
 * Edits show up at once (optimistic), go out one at a time, and the list is
 * re-read from the server once the queue is empty.
 */
class TodoViewModel(application: Application) : AndroidViewModel(application) {
    private val client = NextcloudTodoClient(application)
    private val cache = TodoCache.forApp(application)
    private val writeLock = Mutex()
    private var pendingWrites = 0
    private var edits: TodoEdits? = null
    private var dragging = false
    private var viewingToday = true
    private var loadJob: Job? = null
    private var undoJob: Job? = null
    /** Ids for rows shown before the server has given them one; negative, so never sent. */
    private var nextPlaceholderId = -1L
    /** The cache or the account changed since the Todo widget last rendered. */
    private var widgetStale = false

    private val mutableState = MutableStateFlow(TodoUiState(accountName = client.accountName))
    val state: StateFlow<TodoUiState> = mutableState.asStateFlow()

    /** Show [date]'s list; a no-op if it's already the one shown, unless [force]. */
    fun show(date: LocalDate, isToday: Boolean, force: Boolean = false) {
        val key = date.toString()
        val current = mutableState.value
        if (!current.connected) return
        if (!force && key == current.requestedDate && current.day != null) return
        viewingToday = isToday
        if (key != current.requestedDate) {
            // Show the cached copy right away while the real one loads.
            val cached = cache.load(key)?.let { entry -> runCatching { parseTodoDay(entry.json) }.getOrNull() }
            mutableState.update {
                it.copy(requestedDate = key, day = cached, fresh = false, offline = false, message = null, failedTask = null, undo = null)
            }
        }
        reload(silent = false)
    }

    /** Re-read from the server, keeping what's on screen meanwhile. */
    fun refresh() = reload(silent = mutableState.value.day != null)

    /** Pull-to-refresh: like [refresh], but drives the indicator. */
    fun pullToRefresh() {
        mutableState.update { it.copy(refreshing = true) }
        reload(silent = true)
        // However the load ends (done, failed, cancelled by a newer one), let the indicator go.
        loadJob?.invokeOnCompletion { mutableState.update { it.copy(refreshing = false) } }
            ?: mutableState.update { it.copy(refreshing = false) }
    }

    /** Picks up changes made elsewhere (web UI, the agent) while the tab is
     *  on screen. Called every [POLL_INTERVAL_MS]: asks the server for the
     *  day's version and fetches the whole day only when it moved. Skips a
     *  beat while edits are going out or a load is already running. Doubles
     *  as the automatic retry when offline. */
    fun poll() {
        if (dragging || pendingWrites > 0 || loadJob?.isActive == true) return
        val current = mutableState.value
        val day = current.day
        if (day?.version == null || !current.fresh || current.offline) {
            reload(silent = true)
            return
        }
        loadJob = viewModelScope.launch {
            val server = try {
                client.dayVersion(day.day)
            } catch (error: TodoException) {
                null // fall through to a full reload, which handles offline/errors
            }
            if (pendingWrites > 0 || mutableState.value.day !== day) return@launch
            if (todoNeedsReload(day.version, server)) reload(silent = true)
        }
    }

    /** On ON_STOP: let the home-screen widget pick up what this session fetched or changed. */
    fun flushWidget() {
        if (!widgetStale) return
        widgetStale = false
        val context = getApplication<Application>()
        viewModelScope.launch {
            if (client.accountName != null) scheduleTodoWidgetSync(context)
            refreshTodoWidgets(context)
        }
    }

    fun clearMessage() = mutableState.update { it.copy(message = null, failedTask = null) }

    fun showMessage(message: String) = mutableState.update { it.copy(message = message, failedTask = null) }

    fun onConnected(account: SingleSignOnAccount) {
        client.connect(account)
        widgetStale = true
        mutableState.update { TodoUiState(accountName = account.name) }
    }

    fun disconnect() {
        client.disconnect()
        widgetStale = true
        loadJob?.cancel()
        mutableState.update { TodoUiState() }
    }

    fun toggle(item: TodoItem) {
        val cascade = mutableState.value.day?.completeSubtasks == true
        write("Update “${item.title.take(48)}”", item, optimistic = { items ->
            withCompleted(items, item.id, !item.completed, cascade)
        }) { client.complete(item.id, !item.completed) }
    }

    /** The "Add a task" box, once a gap is picked: the new item goes exactly there. */
    fun addAt(title: String, slot: TodoSlot) {
        val placeholder = TodoItem(id = nextPlaceholderId--, source = TodoSource.QUICK, title = title, completed = false, parentId = null)
        write(optimistic = { withInserted(it, slot, placeholder) }) { date ->
            client.createQuick(date, title, afterId = slot.afterId)
        }
    }

    /** A new line right below [item] (after its subtasks), at the same level. */
    fun addAfter(item: TodoItem, title: String, onCreated: (Long) -> Unit = {}) =
        write { date -> onCreated(client.createQuick(date, title, afterId = item.id)) }

    fun addSubtask(item: TodoItem, title: String, onCreated: (Long) -> Unit = {}) =
        write { date -> onCreated(client.createQuick(date, title, parentId = item.id)) }

    fun rename(item: TodoItem, title: String) {
        val trimmed = title.trim()
        if (trimmed.isEmpty() || trimmed == item.title) return
        write("Rename", item, optimistic = { items -> items.map { if (it.id == item.id) it.copy(title = trimmed) else it } }) {
            client.rename(item.id, trimmed)
        }
    }

    /** A task is trashed in Tasks too (with its subtasks); either way it can be undone for a moment. */
    fun delete(item: TodoItem) = removeBlock(item, "Delete") {
        client.delete(item.id)?.let { TodoUndo(it, "Deleted \u201c${item.title}\u201d") }
    }

    /** Off today's list for [days] days; it's placed on that day when the day starts. */
    fun postpone(item: TodoItem, days: Int) = removeBlock(item, "Postpone") {
        val (trash, due) = client.postpone(item.id, days)
        trash?.let { TodoUndo(it, "\u201c${item.title}\u201d comes back ${returnLabel(due, days)}") }
    }

    fun undo() {
        val offer = mutableState.value.undo ?: return
        dismissUndo()
        write { client.restore(offer.trash) }
    }

    fun dismissUndo() {
        undoJob?.cancel()
        mutableState.update { it.copy(undo = null) }
    }

    /** [item] and its subtasks leave the list at once; [call] answers with what Undo would restore. */
    private fun removeBlock(item: TodoItem, action: String, call: suspend () -> TodoUndo?) {
        val items = mutableState.value.day?.items ?: return
        val block = todoBlock(items, item.id)
        write("$action “${item.title.take(48)}”", item, optimistic = { list -> list.filter { it.id !in block } }) {
            call()?.let(::offerUndo)
        }
    }

    private fun offerUndo(offer: TodoUndo) {
        undoJob?.cancel()
        mutableState.update { it.copy(undo = offer) }
        undoJob = viewModelScope.launch {
            delay(UNDO_MS)
            mutableState.update { if (it.undo == offer) it.copy(undo = null) else it }
        }
    }

    fun move(item: TodoItem, move: TodoMove) {
        val items = mutableState.value.day?.items ?: return
        reorderedIds(items, item.id, move)?.let(::reorder)
    }

    /** Save a whole new order at once (the end of a drag); one request however far it moved. */
    fun reorder(order: List<Long>) {
        val items = mutableState.value.day?.items ?: return
        if (order == items.map { it.id }) return
        write("Reorder", optimistic = { rows ->
            if (rows.map { it.id }.toSet() == order.toSet()) inOrder(rows, order) else rows
        }) { date ->
            if (edits?.accepts(order) != true) throw TodoException("The list changed. Refresh and retry.", true)
            client.reorder(date, order)
        }
    }

    /** While a row is being dragged, polling would reshuffle the list under the finger. */
    fun setDragging(dragging: Boolean) {
        this.dragging = dragging
    }

    private fun write(
        action: String = "Save",
        target: TodoItem? = null,
        optimistic: (List<TodoItem>) -> List<TodoItem> = { it },
        call: suspend (date: String) -> Unit,
    ) {
        val current = mutableState.value
        val day = current.day ?: return
        if (!current.canEdit) return
        loadJob?.cancel()
        val queue = edits ?: TodoEdits(day.items).also { edits = it }
        queue.enqueue(optimistic)
        mutableState.update { it.copy(day = day.copy(items = queue.items), loading = false) }
        pendingWrites++
        viewModelScope.launch {
            writeLock.withLock {
                val failure = try {
                    if (current.accountName != client.accountName) throw TodoException("Account changed", false)
                    call(day.day)
                    null
                } catch (error: CancellationException) {
                    throw error
                } catch (error: Exception) {
                    "$action failed. ${error.message?.take(160) ?: "Refresh and retry."}"
                }
                queue.finish(failure == null)
                pendingWrites--
                if (current.accountName == client.accountName) {
                    mutableState.update {
                        val shown = if (it.day?.day == day.day && it.fresh) {
                            it.day.copy(items = queue.items, version = null)
                        } else it.day
                        if (failure == null) it.copy(day = shown)
                        else it.copy(
                            day = shown,
                            message = failure,
                            failedTask = target?.takeIf { row -> row.source == TodoSource.TASK }?.id,
                        )
                    }
                }
                if (pendingWrites == 0) {
                    edits = null
                    reload(silent = true)
                }
            }
        }
    }

    private fun reload(silent: Boolean) {
        if (pendingWrites > 0) return
        val key = mutableState.value.requestedDate ?: return
        loadJob?.cancel()
        loadJob = viewModelScope.launch {
            if (!silent) mutableState.update { it.copy(loading = true) }
            try {
                val (json, day) = client.dayFollowingRollover(key, viewingToday)
                withContext(Dispatchers.IO) { cache.store(key, json) }
                widgetStale = true
                // A write started while this was in flight; its own reload will follow.
                if (pendingWrites > 0) {
                    mutableState.update { it.copy(loading = false) }
                    return@launch
                }
                mutableState.update {
                    it.copy(day = day, fresh = true, offline = false, cachedAt = null, loading = false)
                }
            } catch (error: TodoException) {
                if (error.reachedServer) {
                    mutableState.update { it.copy(loading = false, fresh = false, message = it.message ?: error.message) }
                } else {
                    val cached = withContext(Dispatchers.IO) { cache.load(key) }
                    mutableState.update {
                        it.copy(
                            day = it.day ?: cached?.let { entry -> runCatching { parseTodoDay(entry.json) }.getOrNull() },
                            fresh = false,
                            offline = true,
                            cachedAt = cached?.fetchedAtMillis,
                            loading = false,
                            message = it.message ?: if (cached == null) error.message else null,
                        )
                    }
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: RuntimeException) {
                // Malformed JSON (e.g. a login page instead of the API) must not crash the app.
                mutableState.update {
                    it.copy(loading = false, fresh = false, message = it.message ?: "Unexpected answer from Nextcloud. Refresh or reconnect.")
                }
            }
        }
    }

    override fun onCleared() {
        client.close()
    }

    companion object {
        const val POLL_INTERVAL_MS = 10_000L
        private const val UNDO_MS = 8_000L
        private val returnDayFormat = DateTimeFormatter.ofPattern("EEE d MMM")

        /** "tomorrow", or the weekday and date, like the web UI's `whenLabel`. */
        private fun returnLabel(due: String?, days: Int): String = when {
            days == 1 -> "tomorrow"
            due == null -> "in $days days"
            else -> runCatching { "on " + LocalDate.parse(due).format(returnDayFormat) }.getOrElse { "in $days days" }
        }
    }
}
