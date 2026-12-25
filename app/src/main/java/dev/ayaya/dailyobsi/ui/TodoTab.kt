package dev.ayaya.dailyobsi.ui

import android.os.Build
import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.zIndex
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.Snackbar
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.ui.platform.LocalFocusManager
import dev.ayaya.dailyobsi.todo.TodoSlot
import dev.ayaya.dailyobsi.todo.canPostpone
import dev.ayaya.dailyobsi.todo.postponeDays
import dev.ayaya.dailyobsi.todo.todoInsertSlots
import java.time.LocalDate
import java.time.ZoneOffset
import dev.ayaya.dailyobsi.todo.inOrder
import dev.ayaya.dailyobsi.todo.todoBlock
import dev.ayaya.dailyobsi.todo.todoNeighbor
import kotlin.math.abs
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.VerticalAlignBottom
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt
import dev.ayaya.dailyobsi.todo.SeparatorKind
import dev.ayaya.dailyobsi.todo.TodoMove
import dev.ayaya.dailyobsi.todo.TodoItem
import dev.ayaya.dailyobsi.todo.TodoSource
import dev.ayaya.dailyobsi.todo.canAddSubtask
import dev.ayaya.dailyobsi.todo.canDelete
import dev.ayaya.dailyobsi.todo.canRename
import dev.ayaya.dailyobsi.todo.reorderedIds
import dev.ayaya.dailyobsi.todo.separatorKind
import dev.ayaya.dailyobsi.todo.todoCheckable
import dev.ayaya.dailyobsi.todo.todoDepths
import dev.ayaya.dailyobsi.todo.todoSourceLabel
import java.text.DateFormat
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Date

/** A line being typed in place: a new item below/under [targetId], or a rename of it. */
private data class Draft(val kind: Kind, val targetId: Long, val fallbackId: Long = targetId) {
    enum class Kind { AFTER, SUBTASK, RENAME }
}

/** The Nextcloud Daily Todo tab: the server's list for the open note's date. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun TodoTab(
    state: TodoUiState,
    model: TodoViewModel,
    onAtTopChanged: (Boolean) -> Unit,
    isActive: Boolean = true,
) {
    val day = state.day
    // Keep hidden rows in the server order and cache. Explicit refresh restores visibility.
    var hidden by remember(state.accountName, day?.day) { mutableStateOf(emptySet<Long>()) }
    fun refresh() {
        hidden = emptySet()
        model.clearMessage()
        model.pullToRefresh()
    }
    var draft by remember(state.requestedDate) { mutableStateOf<Draft?>(null) }
    // "Add a task" doesn't add straight away: [placing] is the typed title while the
    // list shows a gap between every two rows, and tapping one puts it there.
    var addText by remember(state.requestedDate) { mutableStateOf("") }
    var placing by remember(state.requestedDate) { mutableStateOf<String?>(null) }
    var confirmDelete by remember { mutableStateOf<TodoItem?>(null) }
    var postponing by remember { mutableStateOf<TodoItem?>(null) }
    val focusManager = LocalFocusManager.current
    val keyboardVisible = WindowInsets.isImeVisible
    var addFocused by remember(state.requestedDate) { mutableStateOf(false) }
    var imeWasVisible by remember(state.requestedDate) { mutableStateOf(false) }

    // A different day means a different list; don't carry focus across it.
    LaunchedEffect(state.requestedDate) { focusManager.clearFocus(force = true) }
    // Leave the add field when the tab goes away, so coming back doesn't land
    // with the keyboard still up.
    LaunchedEffect(isActive) {
        if (!isActive) {
            addFocused = false
            focusManager.clearFocus(force = true)
        }
    }
    // On Android 13+ the IME swallows the back press while the keyboard is up.
    // Once it closes, drop focus too, so back really leaves the field.
    LaunchedEffect(keyboardVisible, addFocused) {
        if (keyboardVisible) {
            imeWasVisible = true
        } else if (imeWasVisible) {
            imeWasVisible = false
            if (addFocused) focusManager.clearFocus()
        }
    }
    BackHandler(enabled = addFocused) { focusManager.clearFocus() }

    fun stopPlacing() {
        placing?.let { addText = it }
        placing = null
    }
    BackHandler(enabled = placing != null, onBack = ::stopPlacing)
    val listState = rememberLazyListState()
    val latestOnAtTopChanged by rememberUpdatedState(onAtTopChanged)
    val latestItems by rememberUpdatedState(day?.items.orEmpty())
    val haptics = LocalHapticFeedback.current
    val fallbackRowPx = with(LocalDensity.current) { 56.dp.toPx() }
    val edgePx = with(LocalDensity.current) { 72.dp.toPx() }

    // Long-press drag: [preview] is the order on screen while dragging (nothing is saved
    // until the finger lifts), [dragOffset] how far the dragged block sits from its slot.
    var dragId by remember { mutableStateOf<Long?>(null) }
    var dragOffset by remember { mutableFloatStateOf(0f) }
    var preview by remember { mutableStateOf<List<TodoItem>?>(null) }

    /** Swap the dragged block past a sibling once it's dragged over half of it. */
    fun settle() {
        val id = dragId ?: return
        var current = preview ?: return
        val sizes = listState.layoutInfo.visibleItemsInfo.associate { it.key to it.size }
        while (dragOffset != 0f) {
            val dir = if (dragOffset > 0) 1 else -1
            val neighbor = todoNeighbor(current, id, dir) ?: break
            val height = todoBlock(current, neighbor).sumOf { (sizes[it]?.toFloat() ?: fallbackRowPx).toDouble() }.toFloat()
            if (abs(dragOffset) < height / 2) break
            current = inOrder(current, reorderedIds(current, id, dir) ?: break)
            dragOffset -= dir * height
        }
        preview = current
    }

    fun endDrag() {
        val order = preview?.map { it.id }
        dragId = null
        dragOffset = 0f
        model.setDragging(false)
        // The optimistic reorder lands before the preview goes, so nothing jumps back.
        order?.let(model::reorder)
        preview = null
    }

    // Near the top/bottom edge, scroll the list under the dragged row.
    LaunchedEffect(dragId) {
        val id = dragId ?: return@LaunchedEffect
        while (true) {
            withFrameNanos { }
            val info = listState.layoutInfo
            val row = info.visibleItemsInfo.firstOrNull { it.key == id } ?: continue
            val top = row.offset + dragOffset
            val step = when {
                top < info.viewportStartOffset + edgePx -> -12f
                top + row.size > info.viewportEndOffset - edgePx -> 12f
                else -> 0f
            }
            if (step != 0f) {
                val moved = listState.scrollBy(step)
                dragOffset += moved
                settle()
            }
        }
    }
    LaunchedEffect(listState) {
        snapshotFlow { listState.firstVisibleItemIndex == 0 && listState.firstVisibleItemScrollOffset == 0 }
            .collect { latestOnAtTopChanged(it) }
    }

    // The add bar floats over the list (the list scrolls behind it) instead of
    // taking a row at the bottom. imePadding lifts the whole page, and with it
    // the bar, clear of the keyboard.
    val showAddBar = day != null && state.canEdit && placing == null
    val addLayer = rememberGraphicsLayer()
    val density = LocalDensity.current
    val blurRadius = with(density) { 20.dp.toPx() }
    val barSide = with(density) { 8.dp.toPx() }
    val barBottom = with(density) { 8.dp.toPx() }
    val barHeight = with(density) { 48.dp.toPx() }
    val barCorner = with(density) { 24.dp.toPx() }
    val canBlur = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S

    Box(Modifier.fillMaxSize().imePadding()) {
        // Draw the list normally, then a blurred copy clipped to the bar's
        // pill, so the bar reads as frosted glass over the rows behind it.
        Box(
            Modifier.fillMaxSize().drawWithContent {
                drawContent()
                if (!showAddBar || !canBlur) return@drawWithContent
                // Only the strip around the bar is captured/blurred; blurring the
                // whole screen every scroll frame would cost more than it's worth.
                val stripTop = (size.height - barBottom - barHeight - blurRadius).coerceAtLeast(0f)
                val stripHeight = size.height - stripTop
                if (size.width <= 0f || stripHeight <= 0f) return@drawWithContent
                addLayer.topLeft = IntOffset(0, stripTop.roundToInt())
                addLayer.record(
                    density = this,
                    layoutDirection = layoutDirection,
                    size = IntSize(size.width.roundToInt(), stripHeight.roundToInt()),
                ) {
                    translate(top = -stripTop) {
                        this@drawWithContent.drawContent()
                    }
                }
                val top = size.height - barBottom - barHeight
                val pill = Path().apply {
                    addRoundRect(
                        RoundRect(
                            Rect(barSide, top, size.width - barSide, size.height - barBottom),
                            CornerRadius(barCorner),
                        ),
                    )
                }
                clipPath(pill) {
                    addLayer.renderEffect = BlurEffect(blurRadius, blurRadius)
                    drawLayer(addLayer)
                    addLayer.renderEffect = null
                }
            },
        ) {
        Column(Modifier.fillMaxSize()) {
            state.message?.let { message ->
                Banner(message, MaterialTheme.colorScheme.error) {
                    Column {
                        TextButton(onClick = ::refresh) { Text("Refresh") }
                        val failed = state.failedTask
                        if (failed != null && day != null && day.items.any { it.id == failed }) {
                            TextButton(onClick = {
                                hidden = hidden + todoBlock(day.items, failed)
                                model.clearMessage()
                            }) { Text("Hide until refresh") }
                        }
                        TextButton(onClick = model::clearMessage) { Text("Dismiss") }
                    }
                }
            }
            if (hidden.isNotEmpty()) {
                Banner("Tasks hidden on this device only.", MaterialTheme.colorScheme.onSurfaceVariant) {
                    TextButton(onClick = { hidden = emptySet() }) { Text("Show") }
                }
            }
            if (state.offline) {
                val since = state.cachedAt?.let { " · list from ${DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(it))}" }
                Banner(
                    text = if (day != null) "Offline$since. Read-only until Nextcloud is back." else "Can't reach Nextcloud.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    icon = { Icon(Icons.Filled.CloudOff, contentDescription = null) },
                ) { TextButton(onClick = model::refresh) { Text("Retry") } }
            } else if (placing != null && state.canEdit) {
                Banner(
                    "Tap where \u201c$placing\u201d goes",
                    MaterialTheme.colorScheme.primary,
                    icon = { Icon(Icons.Filled.Add, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
                ) { TextButton(onClick = ::stopPlacing) { Text("Cancel") } }
            } else if (day != null && !day.editable) {
                Banner(
                    if (day.future) "This day hasn't started yet." else "This day is read-only.",
                    MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            PullToRefreshBox(
                isRefreshing = state.refreshing,
                onRefresh = ::refresh,
                modifier = Modifier.fillMaxWidth().weight(1f),
            ) {
                when {
                    day == null && state.loading -> CircularProgressIndicator(Modifier.align(Alignment.Center))
                    day == null -> Unit
                    else -> {
                        val items = preview ?: day.items
                        val depths = remember(items) { todoDepths(items) }
                        val dragBlock = dragId?.let { todoBlock(items, it) }.orEmpty()
                        val checkable = todoCheckable(items).filterNot { it.id in hidden }
                        val placingTitle = placing?.takeIf { state.canEdit }
                        val slots = remember(items, placingTitle != null) {
                            if (placingTitle == null) emptyMap() else todoInsertSlots(items).associateBy { it.index }
                        }
                        fun place(slot: TodoSlot) {
                            val title = placingTitle ?: return
                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                            placing = null
                            model.addAt(title, slot)
                        }
                        @Composable
                        fun Slot(slot: TodoSlot) = PlaceSlot(
                            depth = slot.parentId?.let { (depths[it] ?: 0) + 1 } ?: 0,
                            onClick = { place(slot) },
                        )
                        LazyColumn(
                            state = listState,
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(
                                start = 8.dp,
                                end = 4.dp,
                                // Leave room under the last row for the floating bar.
                                bottom = WindowInsets.navigationBars.asPaddingValues()
                                    .calculateBottomPadding() + ADD_BAR_CLEARANCE,
                            ),
                        ) {
                        item(key = "header") {
                            Column(Modifier.padding(horizontal = 8.dp, vertical = 8.dp)) {
                                val done = checkable.count { it.completed }
                                Text(
                                    "$done of ${checkable.size} done",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Spacer(Modifier.height(6.dp))
                                LinearProgressIndicator(
                                    progress = { if (checkable.isEmpty()) 0f else done / checkable.size.toFloat() },
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                        }
                        if (items.isEmpty()) {
                            item(key = "empty") {
                                Text(
                                    when {
                                        day.editable -> "Nothing planned yet."
                                        day.future -> "A day is created when it starts."
                                        else -> "Nothing was recorded on this day."
                                    },
                                    Modifier.fillMaxWidth().padding(24.dp),
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                        itemsIndexed(items, key = { _, it -> it.id }) { index, item ->
                            if (item.id in hidden) return@itemsIndexed
                            val depth = depths[item.id] ?: 0
                            // Rows wait while a new item is being placed, and one only on screen
                            // (not saved yet, negative id) can't be acted on.
                            val rowCanEdit = state.canEdit && placingTitle == null && item.id > 0
                            // A just-added item isn't in the list until the reload lands; keep
                            // the line under the previous one meanwhile.
                            val rowDraft = draft?.takeIf {
                                it.targetId == item.id ||
                                    (it.fallbackId == item.id && items.none { other -> other.id == it.targetId })
                            }
                            val lifted = item.id in dragBlock
                            Column(
                                (if (lifted) {
                                    Modifier.zIndex(1f).graphicsLayer {
                                        translationY = dragOffset
                                        shadowElevation = 8.dp.toPx()
                                        shape = RoundedCornerShape(12.dp)
                                        clip = true
                                    }.background(MaterialTheme.colorScheme.surfaceContainerHigh)
                                } else {
                                    Modifier.animateItem()
                                }).pointerInput(item.id, rowCanEdit) {
                                    if (!rowCanEdit) return@pointerInput
                                    detectDragGesturesAfterLongPress(
                                        onDragStart = {
                                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                            draft = null
                                            preview = latestItems
                                            dragOffset = 0f
                                            dragId = item.id
                                            model.setDragging(true)
                                        },
                                        onDrag = { change, amount ->
                                            change.consume()
                                            dragOffset += amount.y
                                            settle()
                                        },
                                        onDragEnd = ::endDrag,
                                        onDragCancel = ::endDrag,
                                    )
                                },
                            ) {
                                slots[index]?.let { Slot(it) }
                                TodoRow(
                                    item = item,
                                    depth = depth,
                                    subtitle = subtitle(item, items),
                                    canEdit = rowCanEdit,
                                    canPostpone = canPostpone(item, day),
                                    renaming = rowDraft?.kind == Draft.Kind.RENAME,
                                    canMoveUp = reorderedIds(items, item.id, -1) != null,
                                    canMoveDown = reorderedIds(items, item.id, 1) != null,
                                    onToggle = { model.toggle(item) },
                                    onStartRename = { draft = Draft(Draft.Kind.RENAME, item.id) },
                                    onRename = { title, continueBelow ->
                                        model.rename(item, title)
                                        draft = if (continueBelow) Draft(Draft.Kind.AFTER, item.id) else null
                                    },
                                    onCancel = { draft = null },
                                    onAddSubtask = { draft = Draft(Draft.Kind.SUBTASK, item.id) },
                                    onMove = { delta -> model.move(item, delta) },
                                    onPostpone = { postponing = item },
                                    onDelete = {
                                        if (item.source == TodoSource.TASK) confirmDelete = item else model.delete(item)
                                    },
                                )
                                if (rowDraft != null && rowDraft.kind != Draft.Kind.RENAME) {
                                    val sub = rowDraft.kind == Draft.Kind.SUBTASK
                                    DraftLine(
                                        depth = if (sub) depth + 1 else depth,
                                        onSubmit = { title ->
                                            // Keep going: the next line opens below the one just added.
                                            val next = { id: Long -> draft = Draft(Draft.Kind.AFTER, id, fallbackId = item.id) }
                                            when {
                                                title.isBlank() -> draft = null
                                                sub -> model.addSubtask(item, title.trim(), next)
                                                else -> model.addAfter(item, title.trim(), next)
                                            }
                                        },
                                        onCancel = { draft = null },
                                    )
                                }
                            }
                        }
                        slots[items.size]?.let { slot -> item(key = "slot-end") { Slot(slot) } }
                    }
                }
            }
            state.undo?.let { undo ->
                Snackbar(
                    modifier = Modifier.align(Alignment.BottomCenter).padding(
                        start = 12.dp,
                        end = 12.dp,
                        bottom = WindowInsets.navigationBars.asPaddingValues()
                            .calculateBottomPadding() + ADD_BAR_CLEARANCE,
                    ),
                    action = { TextButton(onClick = model::undo) { Text("Undo") } },
                    dismissAction = {
                        IconButton(onClick = model::dismissUndo) { Icon(Icons.Filled.Close, contentDescription = "Dismiss") }
                    },
                ) { Text(undo.message, maxLines = 2) }
            }
        }
        }
        }
        if (showAddBar) {
            AddBox(
                text = addText,
                onTextChange = { addText = it },
                onAdd = { title ->
                    focusManager.clearFocus()
                    draft = null
                    addText = ""
                    placing = title
                },
                onFocusChange = { addFocused = it },
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 8.dp),
            )
        }
    }

    confirmDelete?.let { item ->
        AlertDialog(
            onDismissRequest = { confirmDelete = null },
            title = { Text("Delete task?") },
            text = { Text("Delete \u201c${item.title}\u201d and its subtasks from the Tasks app too? You can undo this for a few seconds.") },
            confirmButton = {
                TextButton(onClick = { confirmDelete = null; model.delete(item) }) { Text("Delete from Tasks") }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = null }) { Text("Cancel") } },
        )
    }
    postponing?.let { item ->
        PostponeDialog(
            item = item,
            today = day?.logicalToday.orEmpty(),
            onPick = { days -> postponing = null; model.postpone(item, days) },
            onDismiss = { postponing = null },
        )
    }
}

/** A gap a new item can be dropped into while placing: a "+" and an accent line at its level. */
@Composable
private fun PlaceSlot(depth: Int, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth()
            .padding(start = INDENT * depth + 4.dp, end = 8.dp)
            .height(36.dp)
            .clip(RoundedCornerShape(18.dp))
            .clickable(onClickLabel = "Place here", onClick = onClick)
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Filled.Add, contentDescription = "Place here", tint = colors.primary, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        HorizontalDivider(Modifier.weight(1f), thickness = 2.dp, color = colors.primary.copy(alpha = 0.45f))
    }
}

/** Pick the day an item comes back: tomorrow by default, up to a year ahead of the server's today. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PostponeDialog(item: TodoItem, today: String, onPick: (Int) -> Unit, onDismiss: () -> Unit) {
    val start = remember(today) { runCatching { LocalDate.parse(today) }.getOrElse { LocalDate.now() } }
    fun dateOf(millis: Long) = java.time.Instant.ofEpochMilli(millis).atZone(ZoneOffset.UTC).toLocalDate()
    val years = start.year..start.plusDays(365).year
    val pickerState = rememberDatePickerState(
        initialSelectedDateMillis = start.plusDays(1).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(),
        yearRange = years,
        selectableDates = remember(today) {
            object : SelectableDates {
                override fun isSelectableDate(utcTimeMillis: Long) = postponeDays(today, dateOf(utcTimeMillis)) != null
                override fun isSelectableYear(year: Int) = year in years
            }
        },
    )
    val days = pickerState.selectedDateMillis?.let { postponeDays(today, dateOf(it)) }
    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = { TextButton(onClick = { days?.let(onPick) }, enabled = days != null) { Text("Postpone") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    ) {
        DatePicker(
            state = pickerState,
            title = {
                Text(
                    "Postpone \u201c${item.title}\u201d",
                    Modifier.padding(start = 24.dp, end = 12.dp, top = 16.dp),
                    maxLines = 2,
                )
            },
        )
    }
}

@Composable
private fun Banner(
    text: String,
    color: Color,
    icon: (@Composable () -> Unit)? = null,
    action: (@Composable () -> Unit)? = null,
) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        icon?.invoke()
        Text(text, Modifier.weight(1f), color = color, style = MaterialTheme.typography.bodyMedium)
        action?.invoke()
    }
}

/** "Add a task": a soft rounded pill (no outline) that lights up in the accent
 *  colour when focused. Enter adds and the box stays focused for the next one. */
@Composable
private fun AddBox(
    text: String,
    onTextChange: (String) -> Unit,
    onAdd: (String) -> Unit,
    modifier: Modifier = Modifier,
    onFocusChange: (Boolean) -> Unit = {},
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val colors = MaterialTheme.colorScheme
    fun submit() {
        val title = text.trim()
        if (title.isNotEmpty()) onAdd(title) else onTextChange("")
    }
    val shape = RoundedCornerShape(24.dp)
    BasicTextField(
        value = text,
        onValueChange = { onTextChange(it.replace("\n", "")) },
        modifier = modifier
            .fillMaxWidth()
            .shadow(6.dp, shape, clip = false)
            .onFocusChanged { onFocusChange(it.isFocused) },
        singleLine = true,
        interactionSource = interaction,
        textStyle = MaterialTheme.typography.bodyLarge.copy(color = colors.onSurface),
        cursorBrush = SolidColor(colors.primary),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done, capitalization = KeyboardCapitalization.Sentences),
        keyboardActions = KeyboardActions(onDone = { submit() }),
        decorationBox = { field ->
            Row(
                Modifier.fillMaxWidth()
                    .height(48.dp)
                    .clip(shape)
                    // Slightly translucent so rows keep showing as they scroll
                    // underneath the floating bar.
                    .background(
                        if (focused) colors.primaryContainer.copy(alpha = 0.72f)
                        else colors.surfaceContainerHigh.copy(alpha = 0.92f),
                    )
                    .border(if (focused) 1.5.dp else 0.dp, if (focused) colors.primary else Color.Transparent, shape)
                    .padding(start = 14.dp, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    Icons.Filled.Add,
                    contentDescription = null,
                    tint = if (focused) colors.primary else colors.onSurfaceVariant,
                )
                Spacer(Modifier.width(10.dp))
                Box(Modifier.weight(1f)) {
                    if (text.isEmpty()) {
                        Text("Add a task", style = MaterialTheme.typography.bodyLarge, color = colors.onSurfaceVariant)
                    }
                    field()
                }
                if (text.isNotBlank()) {
                    FilledTonalIconButton(onClick = ::submit, modifier = Modifier.size(40.dp)) {
                        Icon(Icons.AutoMirrored.Filled.ArrowForward, contentDescription = "Add")
                    }
                }
            }
        },
    )
}

@Composable
private fun TodoRow(
    item: TodoItem,
    depth: Int,
    subtitle: String,
    canEdit: Boolean,
    canPostpone: Boolean,
    renaming: Boolean,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    onToggle: () -> Unit,
    onStartRename: () -> Unit,
    onRename: (title: String, continueBelow: Boolean) -> Unit,
    onCancel: () -> Unit,
    onAddSubtask: () -> Unit,
    onMove: (TodoMove) -> Unit,
    onPostpone: () -> Unit,
    onDelete: () -> Unit,
) {
    val separator = separatorKind(item.title)
    if (separator != null) {
        // Dividers and gaps span the whole row; a quick (yours) one gets its menu on top
        // at the end, everything else needs no slot for it.
        Box(
            Modifier.fillMaxWidth().padding(start = INDENT * depth).height(if (canEdit && canDelete(item)) 48.dp else 24.dp),
            contentAlignment = Alignment.CenterEnd,
        ) {
            if (separator == SeparatorKind.RULE) {
                HorizontalDivider(Modifier.fillMaxWidth().padding(horizontal = 12.dp).align(Alignment.Center))
            }
            if (canEdit && canDelete(item)) {
                Box(Modifier.background(MaterialTheme.colorScheme.surface, CircleShape)) {
                    RowMenu(
                        item = item,
                        canMoveUp = canMoveUp,
                        canMoveDown = canMoveDown,
                        onRename = onStartRename,
                        onAddSubtask = onAddSubtask,
                        onMove = onMove,
                        canPostpone = canPostpone,
                        onPostpone = onPostpone,
                        onDelete = onDelete,
                    )
                }
            }
        }
        return
    }
    Row(
        Modifier.fillMaxWidth().padding(start = INDENT * depth),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(checked = item.completed, onCheckedChange = { onToggle() }, enabled = canEdit)
        if (renaming) {
            InlineField(
                initial = item.title,
                modifier = Modifier.weight(1f),
                onSubmit = { onRename(it, true) },
                onCancel = onCancel,
            )
        } else {
            Column(
                Modifier.weight(1f)
                    .clickable(enabled = canEdit && canRename(item), onClick = onStartRename)
                    .padding(vertical = 8.dp),
            ) {
                Text(
                    item.title,
                    style = MaterialTheme.typography.bodyLarge,
                    textDecoration = if (item.completed) TextDecoration.LineThrough else null,
                    color = if (item.completed) {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    } else {
                        MaterialTheme.colorScheme.onSurface
                    },
                )
                if (subtitle.isNotEmpty()) {
                    Text(
                        subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                item.error?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                }
            }
        }
        if (canEdit && !renaming) {
            RowMenu(
                item = item,
                canMoveUp = canMoveUp,
                canMoveDown = canMoveDown,
                onRename = onStartRename,
                onAddSubtask = onAddSubtask,
                onMove = onMove,
                canPostpone = canPostpone,
                onPostpone = onPostpone,
                onDelete = onDelete,
            )
        } else {
            Spacer(Modifier.width(48.dp))
        }
    }
}

@Composable
private fun RowMenu(
    item: TodoItem,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    onRename: () -> Unit,
    onAddSubtask: () -> Unit,
    onMove: (TodoMove) -> Unit,
    canPostpone: Boolean,
    onPostpone: () -> Unit,
    onDelete: () -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }) {
            Icon(Icons.Filled.MoreVert, contentDescription = "Actions for ${item.title}")
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            if (canRename(item)) {
                DropdownMenuItem(
                    text = { Text("Rename") },
                    leadingIcon = { Icon(Icons.Filled.Edit, null) },
                    onClick = { open = false; onRename() },
                )
            }
            if (canAddSubtask(item)) {
                DropdownMenuItem(
                    text = { Text("Add subtask") },
                    leadingIcon = { Icon(Icons.AutoMirrored.Filled.ArrowForward, null) },
                    onClick = { open = false; onAddSubtask() },
                )
            }
            DropdownMenuItem(
                text = { Text("Move up") },
                leadingIcon = { Icon(Icons.Filled.ArrowUpward, null) },
                enabled = canMoveUp,
                onClick = { open = false; onMove(TodoMove.UP) },
            )
            DropdownMenuItem(
                text = { Text("Move down") },
                leadingIcon = { Icon(Icons.Filled.ArrowDownward, null) },
                enabled = canMoveDown,
                onClick = { open = false; onMove(TodoMove.DOWN) },
            )
            DropdownMenuItem(
                text = { Text("Move to bottom") },
                leadingIcon = { Icon(Icons.Filled.VerticalAlignBottom, null) },
                enabled = canMoveDown,
                onClick = { open = false; onMove(TodoMove.BOTTOM) },
            )
            if (canPostpone) {
                DropdownMenuItem(
                    text = { Text("Postpone\u2026") },
                    leadingIcon = { Icon(Icons.Filled.Schedule, null) },
                    onClick = { open = false; onPostpone() },
                )
            }
            if (canDelete(item)) {
                DropdownMenuItem(
                    text = { Text("Delete") },
                    leadingIcon = { Icon(Icons.Filled.Delete, null) },
                    onClick = { open = false; onDelete() },
                )
            }
        }
    }
}

/** The line that opens below an item: Enter adds and keeps a fresh line open, Enter on empty closes it. */
@Composable
private fun DraftLine(depth: Int, onSubmit: (String) -> Unit, onCancel: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(start = INDENT * depth + 48.dp, end = 48.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        InlineField(
            initial = "",
            placeholder = "New item (Enter to add, empty to stop)",
            modifier = Modifier.weight(1f),
            clearOnSubmit = true,
            onSubmit = onSubmit,
            onCancel = onCancel,
        )
    }
}

@Composable
private fun InlineField(
    initial: String,
    modifier: Modifier,
    placeholder: String? = null,
    clearOnSubmit: Boolean = false,
    onSubmit: (String) -> Unit,
    onCancel: () -> Unit,
) {
    var value by remember(initial) { mutableStateOf(TextFieldValue(initial, TextRange(initial.length))) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    TextField(
        value = value,
        onValueChange = { value = it.copy(text = it.text.replace("\n", "")) },
        modifier = modifier,
        placeholder = placeholder?.let { { Text(it) } },
        singleLine = true,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = {
            onSubmit(value.text)
            if (clearOnSubmit) value = TextFieldValue("")
        }),
        trailingIcon = {
            TextButton(onClick = onCancel) { Text("Cancel") }
        },
        colors = TextFieldDefaults.colors(
            focusedContainerColor = Color.Transparent,
            unfocusedContainerColor = Color.Transparent,
        ),
    )
}

private val INDENT = 28.dp

/** Space the floating add bar occupies at the bottom of the list, including its margins. */
private val ADD_BAR_CLEARANCE = 72.dp

private val timeFormat: DateTimeFormatter = DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT)
private val dateTimeFormat: DateTimeFormatter = DateTimeFormatter.ofLocalizedDateTime(FormatStyle.SHORT)

/** "Task · 14:00 · Due … · 1/3 subtasks", like the web UI's subname. */
private fun subtitle(item: TodoItem, items: List<TodoItem>): String {
    if (separatorKind(item.title) != null) return ""
    val zone = ZoneId.systemDefault()
    val children = if (item.parentId == null) items.filter { it.parentId == item.id } else emptyList()
    return listOfNotNull(
        todoSourceLabel(item.source).takeIf { item.source != TodoSource.ROUTINE },
        when {
            item.allDay -> "All day"
            item.startsAt != null -> timeFormat.format(Instant.ofEpochSecond(item.startsAt).atZone(zone))
            else -> null
        },
        item.dueAt?.let { "Due " + dateTimeFormat.format(Instant.ofEpochSecond(it).atZone(zone)) },
        children.takeIf { it.isNotEmpty() }?.let { "${it.count { c -> c.completed }}/${it.size} subtasks" },
    ).joinToString(" · ")
}
