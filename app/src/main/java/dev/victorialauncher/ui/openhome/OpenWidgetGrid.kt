// SPDX-License-Identifier: GPL-3.0-or-later
package dev.victorialauncher.ui.openhome

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import dev.victorialauncher.R
import dev.victorialauncher.ui.common.TouchAnchoredMenu
import kotlin.math.roundToInt

/** The gap around a widget, so neighbors in the grid do not touch. */
internal val CARD_GAP = 8.dp

/** The corners every widget is cut to, whatever shape its own background has. */
private val CARD_RADIUS = 28.dp
private val CARD_SHAPE = RoundedCornerShape(CARD_RADIUS)

/** How much of a widget's edge answers to a resize handle. */
private val HANDLE_TOUCH = 40.dp
private val HANDLE_DOT = 16.dp

/** A widget being held after a long press, and where the finger was when the press was felt. */
private class Held(val id: Int, val start: Offset)

/**
 * The widgets of the open screen, each on its cells.
 *
 * A hosted widget is drawn as it comes, with its own background rounded (OpenHostedWidget.kt)
 * and nothing behind it. A card of ours behind it showed as a pale frame around a panel that
 * rarely fills its cells. The near-white card is for what the launcher draws itself.
 *
 * A long press on a widget picks it up. Dragged from there it follows the finger and is set
 * down on the nearest cells when let go, provided nothing else is there. Let go without
 * dragging, it stays selected instead: its menu opens, and a handle on each side resizes it by
 * whole cells. Tapping the wallpaper puts the handles away.
 *
 * The finger is followed from this container and not from the widget, because once the hosted
 * view has recognised a long press it keeps the rest of the touch to itself. The container sees
 * every touch on its way down to the widget, so it can carry on where the widget stopped.
 */
@Composable
internal fun OpenWidgetGrid(
    widgets: List<PlacedWidget>,
    cellWidth: Dp,
    cellHeight: Dp,
    selectedId: Int,
    onSelect: (Int) -> Unit,
    onPlace: (id: Int, cell: Cell) -> Unit,
    onRemove: (id: Int) -> Unit,
    configurable: (id: Int) -> Boolean,
    onConfigure: (id: Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    val haptics = LocalHapticFeedback.current
    val cellW = with(density) { cellWidth.toPx() }
    val cellH = with(density) { cellHeight.toPx() }
    val latestWidgets by rememberUpdatedState(widgets)
    val latestOnPlace by rememberUpdatedState(onPlace)

    // Where the finger is now, in this container. A plain field: it changes with every touch
    // event and nothing is drawn from it.
    val finger = remember { arrayOf(Offset.Zero) }
    var held by remember { mutableStateOf<Held?>(null) }
    var moving by remember { mutableStateOf(false) }
    var dragBy by remember { mutableStateOf(Offset.Zero) }
    var menuOpen by remember { mutableStateOf(false) }
    var menuOffset by remember { mutableStateOf(DpOffset.Zero) }
    // The cells a resize would give the selected widget, while a handle is being dragged.
    var resizeTo by remember { mutableStateOf<Cell?>(null) }

    fun pickUp(id: Int, at: DpOffset) {
        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
        onSelect(id)
        held = Held(id, finger[0])
        moving = false
        dragBy = Offset.Zero
        menuOffset = at
        menuOpen = false
    }

    fun dropTarget(id: Int): Cell? {
        val origin = latestWidgets.firstOrNull { it.id == id }?.cell ?: return null
        return movedCell(origin, dragBy.x / cellW, dragBy.y / cellH)
    }

    Box(
        modifier = modifier.pointerInput(cellW, cellH) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                finger[0] = down.position
                // A new touch never starts out carrying a widget.
                held = null
                moving = false
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    val change = event.changes.firstOrNull { it.id == down.id } ?: break
                    finger[0] = change.position
                    val holding = held
                    if (holding != null && change.pressed) {
                        val by = change.position - holding.start
                        if (!moving && by.getDistance() > viewConfiguration.touchSlop) moving = true
                        if (moving) {
                            dragBy = by
                            // Ours from here on: the widget underneath must not also scroll.
                            change.consume()
                        }
                    }
                    if (!change.pressed) break
                }
                val holding = held
                if (holding != null) {
                    if (moving) {
                        val target = dropTarget(holding.id)
                        if (target != null && canPlace(latestWidgets, holding.id, target)) {
                            latestOnPlace(holding.id, target)
                        }
                    } else {
                        menuOpen = true
                    }
                    held = null
                    moving = false
                    dragBy = Offset.Zero
                }
            }
        },
    ) {
        // Where the widget being carried would land, or would be after a resize.
        val carriedId = held?.id?.takeIf { moving }
        val preview = when {
            carriedId != null -> dropTarget(carriedId)?.let { carriedId to it }
            resizeTo != null -> resizeTo?.let { selectedId to it }
            else -> null
        }
        if (preview != null) {
            val (id, cell) = preview
            val allowed = canPlace(widgets, id, cell)
            val line = if (allowed) OpenHomeColors.Accent else Color(0xFF8A96A3)
            Box(
                modifier = Modifier
                    .offset(cellWidth * cell.col, cellHeight * cell.row)
                    .size(cellWidth * cell.cols, cellHeight * cell.rows)
                    .padding(CARD_GAP)
                    .background(line.copy(alpha = 0.16f), CARD_SHAPE)
                    .border(2.dp, line, CARD_SHAPE),
            )
        }

        widgets.forEach { widget ->
            key(widget.id) {
                val cell = widget.cell
                val carried = carriedId == widget.id
                val selected = selectedId == widget.id
                Box(
                    modifier = Modifier
                        .offset {
                            IntOffset(
                                (cell.col * cellW + if (carried) dragBy.x else 0f).roundToInt(),
                                (cell.row * cellH + if (carried) dragBy.y else 0f).roundToInt(),
                            )
                        }
                        .size(cellWidth * cell.cols, cellHeight * cell.rows)
                        .zIndex(if (carried) 1f else 0f)
                        .graphicsLayer {
                            alpha = if (carried) 0.88f else 1f
                            scaleX = if (carried) 1.03f else 1f
                            scaleY = if (carried) 1.03f else 1f
                        }
                        .padding(CARD_GAP),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .clip(CARD_SHAPE)
                            // For a widget that fails to load and leaves nothing to press on.
                            .pointerInput(widget.id) {
                                detectTapGestures(
                                    onLongPress = { at -> pickUp(widget.id, DpOffset(at.x.toDp(), at.y.toDp())) },
                                )
                            },
                    ) {
                        OpenHostedWidget(
                            widgetId = widget.id,
                            cornerRadius = CARD_RADIUS,
                            onPressAndHold = { x, y ->
                                with(density) { pickUp(widget.id, DpOffset(x.toDp(), y.toDp())) }
                            },
                        )
                    }

                    if (selected && !carried) {
                        Box(Modifier.matchParentSize().border(2.dp, OpenHomeColors.Accent, CARD_SHAPE))
                        Edge.entries.forEach { edge ->
                            ResizeHandle(
                                edge = edge,
                                cell = cell,
                                cellW = cellW,
                                cellH = cellH,
                                onPreview = { resizeTo = it },
                                onDone = { target ->
                                    resizeTo = null
                                    if (target != null && target != cell && canPlace(latestWidgets, widget.id, target)) {
                                        latestOnPlace(widget.id, target)
                                    }
                                },
                            )
                        }
                    }

                    TouchAnchoredMenu(
                        expanded = menuOpen && selected,
                        offset = menuOffset,
                        onDismissRequest = { menuOpen = false },
                    ) {
                        if (configurable(widget.id)) {
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.fold_widget_settings)) },
                                onClick = {
                                    menuOpen = false
                                    onConfigure(widget.id)
                                },
                            )
                        }
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.fold_remove_widget)) },
                            onClick = {
                                menuOpen = false
                                onSelect(-1)
                                onRemove(widget.id)
                            },
                        )
                    }
                }
            }
        }
    }
}

/**
 * One of the four handles on a selected widget. It sits on the middle of its [edge], and
 * dragging it moves that edge by whole cells: [onPreview] as it goes, [onDone] when let go.
 */
@Composable
private fun BoxScope.ResizeHandle(
    edge: Edge,
    cell: Cell,
    cellW: Float,
    cellH: Float,
    onPreview: (Cell) -> Unit,
    onDone: (Cell?) -> Unit,
) {
    val alignment = when (edge) {
        Edge.LEFT -> Alignment.CenterStart
        Edge.TOP -> Alignment.TopCenter
        Edge.RIGHT -> Alignment.CenterEnd
        Edge.BOTTOM -> Alignment.BottomCenter
    }
    val horizontal = edge == Edge.LEFT || edge == Edge.RIGHT
    Box(
        modifier = Modifier
            .align(alignment)
            .size(HANDLE_TOUCH)
            .pointerInput(edge, cell, cellW, cellH) {
                var dragged = 0f
                var target: Cell? = null
                detectDragGestures(
                    onDragStart = {
                        dragged = 0f
                        target = null
                    },
                    onDrag = { change, amount ->
                        change.consume()
                        dragged += if (horizontal) amount.x else amount.y
                        val next = resizedCell(cell, edge, dragged / if (horizontal) cellW else cellH)
                        target = next
                        onPreview(next)
                    },
                    onDragEnd = { onDone(target) },
                    onDragCancel = { onDone(null) },
                )
            },
    ) {
        // The dot sits on the widget's edge itself, half over it and half outside.
        val half = HANDLE_DOT / 2
        Box(
            modifier = Modifier
                .align(alignment)
                .offset(
                    x = when (edge) {
                        Edge.LEFT -> -half
                        Edge.RIGHT -> half
                        else -> 0.dp
                    },
                    y = when (edge) {
                        Edge.TOP -> -half
                        Edge.BOTTOM -> half
                        else -> 0.dp
                    },
                )
                .size(HANDLE_DOT)
                .background(OpenHomeColors.Accent, CircleShape)
                .border(2.dp, Color.White, CircleShape),
        )
    }
}
