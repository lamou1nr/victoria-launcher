// SPDX-License-Identifier: GPL-3.0-or-later
package dev.victorialauncher.ui.openhome

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import dev.victorialauncher.data.foldDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/** [keys] are app keys. [seeded] is false until they have been set for the first time. */
internal data class PinnedApps(val seeded: Boolean, val keys: List<String>)

/**
 * What the open screen remembers: its pinned apps and where its widgets are.
 *
 * Kept under keys of its own, so the closed screen's favorites and widgets are never touched,
 * and in the launcher's one settings store, so Export settings carries all of it without being
 * told about any of these keys.
 */
internal class OpenHomeStore(context: Context) {

    private val store = context.foldDataStore

    private object Keys {
        val PINNED = stringPreferencesKey("fold_open_pinned")
        val PINNED_SEEDED = booleanPreferencesKey("fold_open_pinned_seeded")
        val WIDGETS = stringPreferencesKey("fold_open_widgets")
    }

    /** The taskbar's apps, in order. Not [PinnedApps.seeded] until the first run has filled them in. */
    val pinned: Flow<PinnedApps> = store.data
        .map { prefs ->
            PinnedApps(
                seeded = prefs[Keys.PINNED_SEEDED] == true,
                keys = prefs[Keys.PINNED].orEmpty().lines().filter { it.isNotBlank() },
            )
        }
        .distinctUntilChanged()

    val widgets: Flow<List<PlacedWidget>> = store.data
        .map { prefs -> decodeWidgets(prefs[Keys.WIDGETS].orEmpty()) }
        .distinctUntilChanged()

    /** Sets the pinned apps the first time only; later calls change nothing. */
    suspend fun seedPinned(keys: List<String>) {
        store.edit { prefs ->
            if (prefs[Keys.PINNED_SEEDED] != true) {
                prefs[Keys.PINNED] = keys.joinToString("\n")
                prefs[Keys.PINNED_SEEDED] = true
            }
        }
    }

    suspend fun setPinned(keys: List<String>) {
        store.edit { prefs ->
            prefs[Keys.PINNED] = keys.distinct().joinToString("\n")
            prefs[Keys.PINNED_SEEDED] = true
        }
    }

    /**
     * Puts widget [id] in the first place it fits, trying each of [sizes] (columns to rows) in
     * turn. False when the grid has no room for any of them.
     */
    suspend fun placeWidget(id: Int, sizes: List<Pair<Int, Int>>): Boolean {
        var placed = false
        store.edit { prefs ->
            val current = decodeWidgets(prefs[Keys.WIDGETS].orEmpty())
            if (current.any { it.id == id }) return@edit
            val taken = current.map { it.cell } + CLOCK_CELLS
            val cell = sizes.firstNotNullOfOrNull { (cols, rows) -> firstFree(taken, cols, rows) }
                ?: return@edit
            prefs[Keys.WIDGETS] = encodeWidgets(current + PlacedWidget(id, cell))
            placed = true
        }
        return placed
    }

    /** Gives widget [id] a new place or size. False, and nothing changed, if it may not go there. */
    suspend fun moveWidget(id: Int, cell: Cell): Boolean {
        var moved = false
        store.edit { prefs ->
            val current = decodeWidgets(prefs[Keys.WIDGETS].orEmpty())
            if (current.none { it.id == id } || !canPlace(current, id, cell)) return@edit
            prefs[Keys.WIDGETS] = encodeWidgets(
                current.map { if (it.id == id) it.copy(cell = cell) else it },
            )
            moved = true
        }
        return moved
    }

    suspend fun removeWidget(id: Int) {
        store.edit { prefs ->
            val current = decodeWidgets(prefs[Keys.WIDGETS].orEmpty())
            prefs[Keys.WIDGETS] = encodeWidgets(current.filter { it.id != id })
        }
    }
}
