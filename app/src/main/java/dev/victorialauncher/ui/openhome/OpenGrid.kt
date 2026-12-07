// SPDX-License-Identifier: GPL-3.0-or-later
package dev.victorialauncher.ui.openhome

import kotlin.math.ceil
import kotlin.math.roundToInt

/**
 * The open screen's widget grid, as numbers only: no Compose and no Android, so it can be
 * tested on its own.
 *
 * The grid is a fixed count of cells rather than a fixed cell size. A widget is stored by the
 * cells it covers, so turning the unfolded phone on its side keeps every widget where it was
 * and only changes how large a cell is drawn.
 */
internal const val GRID_COLUMNS = 6
internal const val GRID_ROWS = 6

/** A rectangle of whole cells. [col] and [row] count from the top left, starting at zero. */
internal data class Cell(val col: Int, val row: Int, val cols: Int, val rows: Int) {

    val fits: Boolean
        get() = cols >= 1 && rows >= 1 && col >= 0 && row >= 0 &&
            col + cols <= GRID_COLUMNS && row + rows <= GRID_ROWS

    fun overlaps(other: Cell): Boolean =
        col < other.col + other.cols && other.col < col + cols &&
            row < other.row + other.rows && other.row < row + rows
}

internal data class PlacedWidget(val id: Int, val cell: Cell)

/** Where the launcher draws its own clock. Nothing is placed there automatically. */
internal val CLOCK_CELLS = Cell(col = 0, row = 0, cols = 2, rows = 2)

/**
 * The first place a widget of [cols] by [rows] fits, or null when there is none.
 *
 * Looked for down the right-hand side first and then one column further left at a time, so the
 * first widgets stack up on the right and the middle of the wallpaper is the last to be covered.
 */
internal fun firstFree(occupied: List<Cell>, cols: Int, rows: Int): Cell? {
    if (cols < 1 || rows < 1 || cols > GRID_COLUMNS || rows > GRID_ROWS) return null
    for (col in GRID_COLUMNS - cols downTo 0) {
        for (row in 0..GRID_ROWS - rows) {
            val candidate = Cell(col, row, cols, rows)
            if (occupied.none { it.overlaps(candidate) }) return candidate
        }
    }
    return null
}

/**
 * Whether widget [id] may cover [cell]: inside the grid, clear of the clock and clear of every
 * other widget. Its own present place does not count against it.
 */
internal fun canPlace(widgets: List<PlacedWidget>, id: Int, cell: Cell): Boolean =
    cell.fits && !cell.overlaps(CLOCK_CELLS) &&
        widgets.none { it.id != id && it.cell.overlaps(cell) }

/**
 * [origin] carried [dxCells] across and [dyCells] down, a cell being the unit, and set down on
 * the nearest whole cell that keeps all of it inside the grid.
 */
internal fun movedCell(origin: Cell, dxCells: Float, dyCells: Float): Cell = origin.copy(
    col = (origin.col + dxCells).roundToInt().coerceIn(0, GRID_COLUMNS - origin.cols),
    row = (origin.row + dyCells).roundToInt().coerceIn(0, GRID_ROWS - origin.rows),
)

/** The side of a widget a resize handle sits on. */
internal enum class Edge { LEFT, TOP, RIGHT, BOTTOM }

/**
 * [origin] with one [edge] dragged [deltaCells] cells, right and down being positive. The
 * opposite edge stays where it is, and the result is never less than one cell or outside the
 * grid.
 */
internal fun resizedCell(origin: Cell, edge: Edge, deltaCells: Float): Cell {
    val step = deltaCells.roundToInt()
    return when (edge) {
        Edge.RIGHT -> origin.copy(cols = (origin.cols + step).coerceIn(1, GRID_COLUMNS - origin.col))
        Edge.BOTTOM -> origin.copy(rows = (origin.rows + step).coerceIn(1, GRID_ROWS - origin.row))
        Edge.LEFT -> {
            val right = origin.col + origin.cols
            val col = (origin.col + step).coerceIn(0, right - 1)
            origin.copy(col = col, cols = right - col)
        }
        Edge.TOP -> {
            val bottom = origin.row + origin.rows
            val row = (origin.row + step).coerceIn(0, bottom - 1)
            origin.copy(row = row, rows = bottom - row)
        }
    }
}

/** How many cells a widget asking for at least [minDp] needs, when one cell is [cellDp]. */
internal fun spanFor(minDp: Float, cellDp: Float, max: Int): Int {
    if (cellDp <= 0f) return 1
    return ceil(minDp / cellDp).toInt().coerceIn(1, max)
}

/** One widget to a line: id, column, row, columns, rows. */
internal fun encodeWidgets(widgets: List<PlacedWidget>): String =
    widgets.joinToString("\n") { w ->
        listOf(w.id, w.cell.col, w.cell.row, w.cell.cols, w.cell.rows).joinToString(",")
    }

/**
 * Reads what [encodeWidgets] wrote. A line that does not parse, lies outside the grid, repeats
 * an id or lands on a widget already read is left out rather than allowed to break the screen:
 * the text can come from an imported settings file.
 */
internal fun decodeWidgets(text: String): List<PlacedWidget> {
    val result = ArrayList<PlacedWidget>()
    for (line in text.lineSequence()) {
        val parts = line.trim().split(",").mapNotNull { it.trim().toIntOrNull() }
        if (parts.size != 5) continue
        val widget = PlacedWidget(parts[0], Cell(parts[1], parts[2], parts[3], parts[4]))
        if (widget.id <= 0 || !widget.cell.fits) continue
        if (result.any { it.id == widget.id || it.cell.overlaps(widget.cell) }) continue
        result.add(widget)
    }
    return result
}
