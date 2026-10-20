package dev.ayaya.dailyobsi.todo

import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import java.time.LocalDate
import java.time.temporal.ChronoUnit

/** Where a Daily Todo item comes from (`daily_todo_items.source_type`). */
enum class TodoSource { ROUTINE, EVENT, TASK, QUICK }

data class TodoItem(
    val id: Long,
    val source: TodoSource,
    val title: String,
    val completed: Boolean,
    val parentId: Long?,
    val startsAt: Long? = null,
    val dueAt: Long? = null,
    val allDay: Boolean = false,
    val error: String? = null,
)

/** One day of the Nextcloud Daily Todo list, as `GET /api/day/{date}` returns it. */
data class TodoDay(
    val day: String,
    val logicalToday: String,
    val editable: Boolean,
    val future: Boolean,
    val items: List<TodoItem>,
    /** Fingerprint of everything the day shows; `GET /api/day/{date}/version` returns the same. */
    val version: String? = null,
    /** Board setting: ticking a parent also ticks its subtasks. Off (independent) by default. */
    val completeSubtasks: Boolean = false,
)

enum class SeparatorKind { RULE, SPACE }

/** Rows titled `---` are divider lines and `<br>` rows blank gaps; mirrors the plugin's `separatorKind`. */
fun separatorKind(title: String): SeparatorKind? = when (title.trim().lowercase()) {
    "---", "___" -> SeparatorKind.RULE
    "<br>", "<br/>", "<br />" -> SeparatorKind.SPACE
    else -> null
}

fun parseTodoDay(json: String): TodoDay {
    val root = JsonParser.parseString(json).asJsonObject
    return TodoDay(
        day = root.string("day").orEmpty(),
        logicalToday = root.string("logicalToday").orEmpty(),
        editable = root.bool("editable"),
        future = root.bool("future"),
        items = root.getAsJsonArray("items")?.map { parseItem(it.asJsonObject) }.orEmpty(),
        version = root.string("version"),
        completeSubtasks = root.bool("completeSubtasks"),
    )
}

/** The `{ "version": "…" }` answer of the cheap "has this day changed?" check. */
fun parseDayVersion(json: String): String? = runCatching {
    JsonParser.parseString(json).asJsonObject.string("version")
}.getOrNull()

/** Whether a poll has to fetch the whole day: only when the server's
 *  fingerprint moved, or when there's nothing to compare against. */
fun todoNeedsReload(shown: String?, server: String?): Boolean =
    shown == null || server == null || shown != server

private fun parseItem(o: JsonObject) = TodoItem(
    id = o.get("id").asLong,
    source = when (o.string("source_type")) {
        "routine" -> TodoSource.ROUTINE
        "event" -> TodoSource.EVENT
        "task" -> TodoSource.TASK
        else -> TodoSource.QUICK
    },
    title = o.string("title").orEmpty(),
    completed = o.bool("completed"),
    parentId = o.long("parent_id"),
    startsAt = o.long("starts_at"),
    dueAt = o.long("due_at"),
    allDay = o.bool("all_day"),
    error = o.string("error"),
)

private fun JsonObject.present(key: String): JsonElement? = get(key)?.takeUnless { it.isJsonNull }
private fun JsonObject.string(key: String): String? = present(key)?.asString
private fun JsonObject.long(key: String): Long? = present(key)?.asString?.toLongOrNull()
private fun JsonObject.bool(key: String): Boolean = present(key)?.let {
    // Postgres booleans can arrive as true/false, 0/1 or "t"/"f" depending on the column.
    val raw = it.asString.lowercase()
    raw == "true" || raw == "1" || raw == "t"
} ?: false

/** The plugin answers failures with `{ "error": "…" }`; pull that message out of a body. */
fun serverErrorMessage(body: String?): String? = runCatching {
    JsonParser.parseString(body ?: return null).asJsonObject.string("error")
}.getOrNull()?.takeIf { it.isNotBlank() }

/** The `{ "id": 42 }` answer to creating an item. */
fun createdId(body: String): Long? = runCatching {
    JsonParser.parseString(body).asJsonObject.long("id")
}.getOrNull()

/** A parent is only honoured if it's on the same day (the web UI does the same). */
private fun parentKey(item: TodoItem, known: Set<Long>): Long? =
    item.parentId?.takeIf { it in known }

/** Nesting depth of each item, 0 for top level; capped against parent cycles. */
fun todoDepths(items: List<TodoItem>): Map<Long, Int> {
    val byId = items.associateBy { it.id }
    return items.associate { item ->
        var depth = 0
        var current = item
        while (depth < 20) {
            current = current.parentId?.let(byId::get) ?: break
            depth++
        }
        item.id to depth
    }
}

/** Every item below [id], nearest first, like the plugin's `descendants`. */
fun todoDescendants(items: List<TodoItem>, id: Long): List<TodoItem> {
    val known = items.mapTo(HashSet()) { it.id }
    val byParent = items.groupBy { parentKey(it, known) }
    val out = mutableListOf<TodoItem>()
    val seen = mutableSetOf(id)
    val queue = ArrayDeque(listOf(id))
    while (queue.isNotEmpty()) {
        for (child in byParent[queue.removeFirst()].orEmpty()) {
            if (seen.add(child.id)) {
                out += child
                queue += child.id
            }
        }
    }
    return out
}

/** Rows that can be ticked, i.e. not `---`/`<br>` separators: what "3 of 8 done" counts. */
fun todoCheckable(items: List<TodoItem>): List<TodoItem> = items.filter { separatorKind(it.title) == null }

/** [items] with ticks that haven't reached the server yet applied the way the server will apply them. */
fun withPendingTicks(items: List<TodoItem>, pending: Map<Long, Boolean>, completeSubtasks: Boolean): List<TodoItem> =
    pending.entries.fold(items) { acc, (id, completed) -> withCompleted(acc, id, completed, completeSubtasks) }

/** Optimistic tick, matching the server: subtasks are independent unless the
 *  board's [completeSubtasks] setting is on, and then only ticking cascades,
 *  never unticking. */
fun withCompleted(items: List<TodoItem>, id: Long, completed: Boolean, completeSubtasks: Boolean): List<TodoItem> {
    val targets = buildSet {
        add(id)
        if (completed && completeSubtasks) todoDescendants(items, id).forEach { add(it.id) }
    }
    return items.map { if (it.id in targets) it.copy(completed = completed) else it }
}

/** The full day order after swapping [id] with its previous (-1) or next (+1)
 *  sibling, a parent carrying its subtasks along -- the web UI's `moveItem`.
 *  Null when there's no sibling in that direction. */
fun reorderedIds(items: List<TodoItem>, id: Long, delta: Int): List<Long>? {
    val item = items.firstOrNull { it.id == id } ?: return null
    val known = items.mapTo(HashSet()) { it.id }
    val childrenOf = LinkedHashMap<Long?, MutableList<Long>>()
    for (entry in items) childrenOf.getOrPut(parentKey(entry, known)) { mutableListOf() } += entry.id
    val siblings = childrenOf[parentKey(item, known)] ?: return null
    val from = siblings.indexOf(id)
    val to = from + delta
    if (from < 0 || to !in siblings.indices) return null
    siblings[from] = siblings[to].also { siblings[to] = siblings[from] }
    val order = mutableListOf<Long>()
    val seen = mutableSetOf<Long>()
    fun walk(key: Long?) {
        for (child in childrenOf[key].orEmpty()) {
            if (!seen.add(child)) continue
            order += child
            walk(child)
        }
    }
    walk(null)
    return order
}

/** The sibling [delta] steps away from [id] (same parent), or null at either end. */
fun todoNeighbor(items: List<TodoItem>, id: Long, delta: Int): Long? {
    val item = items.firstOrNull { it.id == id } ?: return null
    val known = items.mapTo(HashSet()) { it.id }
    val siblings = items.filter { parentKey(it, known) == parentKey(item, known) }.map { it.id }
    val index = siblings.indexOf(id)
    return siblings.getOrNull(index + delta)
}

/** [id] and everything below it: what moves together when it's dragged. */
fun todoBlock(items: List<TodoItem>, id: Long): Set<Long> =
    setOf(id) + todoDescendants(items, id).map { it.id }

/** [items] rearranged into [order] (ids from [reorderedIds]); unknown ids are dropped. */
fun inOrder(items: List<TodoItem>, order: List<Long>): List<TodoItem> {
    val byId = items.associateBy { it.id }
    return order.mapNotNull(byId::get)
}

fun canRename(item: TodoItem): Boolean =
    item.source != TodoSource.EVENT && separatorKind(item.title) == null

/** Your own items, and tasks (which the server trashes in the Tasks app too, subtasks included). */
fun canDelete(item: TodoItem): Boolean = item.source == TodoSource.QUICK || item.source == TodoSource.TASK

/** Only today's items can be postponed: your own, and unfinished top-level tasks (a subtask
 *  follows its parent, a finished task stays where it was done) -- the web UI's `canPostpone`. */
fun canPostpone(item: TodoItem, day: TodoDay): Boolean {
    if (!day.editable || day.day != day.logicalToday) return false
    return when (item.source) {
        TodoSource.QUICK -> true
        TodoSource.TASK -> item.parentId == null && !item.completed
        else -> false
    }
}

/** How many days after [today] (`YYYY-MM-DD`) [target] is, if the server accepts it (1-365). */
fun postponeDays(today: String, target: LocalDate): Int? {
    val from = runCatching { LocalDate.parse(today) }.getOrNull() ?: return null
    return ChronoUnit.DAYS.between(from, target).toInt().takeIf { it in 1..365 }
}

/** The `{ "trash": 7 }` answer to a delete or postpone: what Undo restores. */
fun trashId(body: String): Long? = runCatching {
    JsonParser.parseString(body).asJsonObject.long("trash")
}.getOrNull()

/** The `{ "due": "2026-10-21" }` part of a postpone answer: the day the item comes back. */
fun postponedUntil(body: String): String? = runCatching {
    JsonParser.parseString(body).asJsonObject.string("due")
}.getOrNull()

/**
 * A gap between two rows where a new item can be dropped: the server's
 * `afterId` ([afterId] 0 is the very top), the row index it appears above
 * (`items.size` for the end), and the parent the new item gets there.
 */
data class TodoSlot(val afterId: Long, val index: Int, val parentId: Long?)

/**
 * Every place a new item can go, top to bottom. The server inserts after
 * the anchor's whole block, at the anchor's level, so the gap between a
 * parent and its first subtask isn't offered (it would land after the
 * subtasks); between subtasks the new item is a subtask, and below a
 * block's last subtask it's top level again.
 */
fun todoInsertSlots(items: List<TodoItem>): List<TodoSlot> {
    val known = items.mapTo(HashSet()) { it.id }
    val byId = items.associateBy { it.id }
    val slots = mutableListOf(TodoSlot(afterId = 0, index = 0, parentId = null))
    for ((index, item) in items.withIndex()) {
        val nextParent = items.getOrNull(index + 1)?.let { parentKey(it, known) }
        if (nextParent == item.id) continue
        // The row on the next row's level that this gap comes after: the item, or one of its parents.
        val chain = generateSequence(item) { parentKey(it, known)?.let(byId::get) }.take(20).toList()
        val anchor = chain.firstOrNull { parentKey(it, known) == nextParent } ?: chain.last()
        slots += TodoSlot(anchor.id, index + 1, parentKey(anchor, known))
    }
    return slots
}

/** [items] with [added] shown at [slot] until the server's list comes back. */
fun withInserted(items: List<TodoItem>, slot: TodoSlot, added: TodoItem): List<TodoItem> {
    val at = slot.index.coerceIn(0, items.size)
    return items.take(at) + added.copy(parentId = slot.parentId) + items.drop(at)
}

/**
 * The row "Make subtask" puts [id] under: the top-level row right above it, the web UI's
 * `newParentFor`. Only quick items and tasks change parent (routines and events keep their
 * template or calendar nesting), an item with subtasks stays top level, a divider above
 * stops it, and a task only goes under a task (its nesting lives in Tasks).
 */
fun todoNewParent(items: List<TodoItem>, id: Long): TodoItem? {
    val known = items.mapTo(HashSet()) { it.id }
    val item = items.firstOrNull { it.id == id } ?: return null
    if (parentKey(item, known) != null || separatorKind(item.title) != null) return null
    if (item.source != TodoSource.QUICK && item.source != TodoSource.TASK) return null
    if (items.any { parentKey(it, known) == id }) return null
    val topLevel = items.filter { parentKey(it, known) == null }
    val above = topLevel.getOrNull(topLevel.indexOfFirst { it.id == id } - 1) ?: return null
    if (separatorKind(above.title) != null) return null
    if (item.source == TodoSource.TASK && above.source != TodoSource.TASK) return null
    return above
}

fun canMoveOut(item: TodoItem): Boolean =
    item.parentId != null && (item.source == TodoSource.QUICK || item.source == TodoSource.TASK)

/** [items] after `PUT /api/items/{id}/parent`, the server's way: [id] goes after the last
 *  subtask of [parentId], or (null) right after the block of the parent it leaves. */
fun withParent(items: List<TodoItem>, id: Long, parentId: Long?): List<TodoItem> {
    val item = items.firstOrNull { it.id == id } ?: return items
    val anchor = parentId ?: item.parentId ?: return items
    val rest = items.filter { it.id != id }
    val block = todoBlock(rest, anchor)
    val at = rest.indexOfLast { it.id in block } + 1
    if (at == 0) return items
    return rest.take(at) + item.copy(parentId = parentId) + rest.drop(at)
}

/** Checklists are one level deep (the server re-parents deeper ones anyway). */
fun canAddSubtask(item: TodoItem): Boolean =
    item.parentId == null && separatorKind(item.title) == null

/** The source shown under an item's title ("Task · 14:00"). */
fun todoSourceLabel(source: TodoSource): String = when (source) {
    TodoSource.ROUTINE -> "Routine"
    TodoSource.EVENT -> "Event"
    TodoSource.TASK -> "Task"
    TodoSource.QUICK -> "Quick"
}

/** Which date to ask the server for. Viewing today's note asks for the
 *  phone's date; the board's rollover hour can make that a day the server
 *  hasn't started yet (e.g. 01:00 with a 04:00 rollover), in which case
 *  the server's own logical today is the real "today". */
fun todoRetryDate(requested: String, response: TodoDay, viewingToday: Boolean): String? =
    if (viewingToday && response.future && response.logicalToday.isNotEmpty() &&
        response.logicalToday != requested
    ) response.logicalToday else null
