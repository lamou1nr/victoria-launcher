// SPDX-License-Identifier: GPL-3.0-or-later
package dev.victorialauncher.ui.openhome

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OpenGridTest {

    @Test
    fun `cells that only touch do not overlap`() {
        val a = Cell(0, 0, 2, 2)
        assertFalse(a.overlaps(Cell(2, 0, 2, 2)))
        assertFalse(a.overlaps(Cell(0, 2, 2, 2)))
        assertTrue(a.overlaps(Cell(1, 1, 2, 2)))
    }

    @Test
    fun `first widget goes to the top right`() {
        assertEquals(Cell(4, 0, 2, 2), firstFree(listOf(CLOCK_CELLS), 2, 2))
    }

    @Test
    fun `second widget goes under the first`() {
        val taken = listOf(CLOCK_CELLS, Cell(4, 0, 2, 2))
        assertEquals(Cell(4, 2, 2, 2), firstFree(taken, 2, 2))
    }

    @Test
    fun `a full column sends the next widget one column left`() {
        val taken = listOf(CLOCK_CELLS, Cell(4, 0, 2, 6))
        assertEquals(Cell(2, 0, 2, 2), firstFree(taken, 2, 2))
    }

    @Test
    fun `nothing is placed over the clock`() {
        // Everything but the clock's corner is taken.
        val taken = listOf(CLOCK_CELLS, Cell(2, 0, 4, 6), Cell(0, 2, 2, 4))
        assertNull(firstFree(taken, 1, 1))
    }

    @Test
    fun `a widget larger than the grid has no place`() {
        assertNull(firstFree(emptyList(), GRID_COLUMNS + 1, 1))
        assertNull(firstFree(emptyList(), 1, 0))
    }

    @Test
    fun `spans round up and stay inside the grid`() {
        assertEquals(1, spanFor(40f, 130f, GRID_COLUMNS))
        assertEquals(2, spanFor(131f, 130f, GRID_COLUMNS))
        assertEquals(GRID_COLUMNS, spanFor(5000f, 130f, GRID_COLUMNS))
        assertEquals(1, spanFor(0f, 130f, GRID_COLUMNS))
        assertEquals(1, spanFor(200f, 0f, GRID_COLUMNS))
    }

    @Test
    fun `widgets survive a round trip`() {
        val widgets = listOf(PlacedWidget(12, Cell(4, 0, 2, 2)), PlacedWidget(15, Cell(0, 3, 3, 1)))
        assertEquals(widgets, decodeWidgets(encodeWidgets(widgets)))
        assertEquals(emptyList<PlacedWidget>(), decodeWidgets(""))
    }

    @Test
    fun `bad lines are left out`() {
        val text = listOf(
            "12,4,0,2,2",
            "not a widget",
            "13,5,0,2,2", // runs off the right edge
            "14,4,1,1,1", // lands on widget 12
            "12,0,4,1,1", // the same id again
            "-1,0,5,1,1",
            "16,0,4,2,2",
        ).joinToString("\n")
        assertEquals(
            listOf(PlacedWidget(12, Cell(4, 0, 2, 2)), PlacedWidget(16, Cell(0, 4, 2, 2))),
            decodeWidgets(text),
        )
    }

    @Test
    fun `a widget may stay put but not land on another or on the clock`() {
        val widgets = listOf(PlacedWidget(1, Cell(4, 0, 2, 2)), PlacedWidget(2, Cell(4, 2, 2, 2)))
        assertTrue(canPlace(widgets, 1, Cell(4, 0, 2, 2)))
        assertTrue(canPlace(widgets, 1, Cell(2, 0, 2, 2)))
        assertFalse(canPlace(widgets, 1, Cell(4, 1, 2, 2)))
        assertFalse(canPlace(widgets, 1, Cell(1, 1, 2, 2)))
        assertFalse(canPlace(widgets, 1, Cell(5, 0, 2, 2)))
    }

    @Test
    fun `a move snaps to the nearest cell and stays in the grid`() {
        val origin = Cell(2, 2, 2, 2)
        assertEquals(Cell(3, 2, 2, 2), movedCell(origin, 0.6f, 0.4f))
        assertEquals(Cell(2, 1, 2, 2), movedCell(origin, -0.4f, -0.6f))
        assertEquals(Cell(4, 4, 2, 2), movedCell(origin, 9f, 9f))
        assertEquals(Cell(0, 0, 2, 2), movedCell(origin, -9f, -9f))
    }

    @Test
    fun `resizing moves one edge and keeps the opposite one`() {
        val origin = Cell(2, 2, 2, 2)
        assertEquals(Cell(2, 2, 3, 2), resizedCell(origin, Edge.RIGHT, 1.2f))
        assertEquals(Cell(2, 2, 2, 1), resizedCell(origin, Edge.BOTTOM, -0.8f))
        assertEquals(Cell(1, 2, 3, 2), resizedCell(origin, Edge.LEFT, -1f))
        assertEquals(Cell(2, 3, 2, 1), resizedCell(origin, Edge.TOP, 1f))
    }

    @Test
    fun `resizing never goes below one cell or past the grid`() {
        val origin = Cell(2, 2, 2, 2)
        assertEquals(Cell(2, 2, 1, 2), resizedCell(origin, Edge.RIGHT, -9f))
        assertEquals(Cell(2, 2, 4, 2), resizedCell(origin, Edge.RIGHT, 9f))
        assertEquals(Cell(3, 2, 1, 2), resizedCell(origin, Edge.LEFT, 9f))
        assertEquals(Cell(0, 2, 4, 2), resizedCell(origin, Edge.LEFT, -9f))
        assertEquals(Cell(2, 0, 2, 4), resizedCell(origin, Edge.TOP, -9f))
        assertEquals(Cell(2, 2, 2, 4), resizedCell(origin, Edge.BOTTOM, 9f))
    }
}
