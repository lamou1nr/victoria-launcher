// SPDX-License-Identifier: GPL-3.0-or-later
package dev.victorialauncher.ui.openhome

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.zIndex
import dev.victorialauncher.VictoriaApp
import dev.victorialauncher.data.AppInfo
import dev.victorialauncher.ui.home.FavoriteEntry

/** The inner screen of a fold, or a tablet: anything at least this many dp on its short side. */
internal const val OPEN_MIN_WIDTH_DP = 600

/**
 * The line between the open screen and upstream's app list.
 *
 * The app list lives inside upstream's home route and is opened by state held there. The open
 * screen's taskbar needs to open that same list and to know when it has closed, so the home
 * route registers itself here (see [FoldDrawerHook]) and the taskbar asks through this.
 */
@Stable
class FoldDrawer internal constructor() {

    /** Whether the app list is showing, as the home route last reported it. */
    var listVisible by mutableStateOf(false)
        internal set

    /**
     * Whether the list was opened to search, and so shows its search field even when the
     * launcher's own setting leaves the field out. Cleared when the list closes.
     */
    var searching by mutableStateOf(false)
        internal set

    // The newest request to open the list: how many there have been, and whether it is a search.
    internal var requests by mutableIntStateOf(0)
    internal var requestIsSearch = false

    /** Opens the app list; with [search], with the cursor in its search field. */
    fun open(search: Boolean) {
        requestIsSearch = search
        requests++
    }
}

/** Read by upstream's home route, where the app list is told whether it has a search field. */
@Composable
fun foldSearching(): Boolean = LocalFoldDrawer.current?.searching == true

val LocalFoldDrawer = staticCompositionLocalOf<FoldDrawer?> { null }

/**
 * Called from inside upstream's home route, where the app list's state is.
 *
 * Reports [listVisible] to the open screen and gives it [open] to call. Outside [FoldHome]
 * there is nothing to report to and this does nothing.
 */
@Composable
fun FoldDrawerHook(listVisible: Boolean, open: (search: Boolean) -> Unit) {
    val drawer = LocalFoldDrawer.current ?: return
    val latestOpen by rememberUpdatedState(open)
    SideEffect { drawer.listVisible = listVisible }
    DisposableEffect(drawer) { onDispose { drawer.listVisible = false } }
    LaunchedEffect(listVisible) { if (!listVisible) drawer.searching = false }
    LaunchedEffect(drawer.requests) {
        if (drawer.requests == 0) return@LaunchedEffect
        val search = drawer.requestIsSearch
        if (search && !drawer.searching) {
            drawer.searching = true
            // One frame for the search field to exist before it is asked to take the cursor.
            withFrameNanos { }
        }
        latestOpen(search)
    }
}

/**
 * The home destination on a fold: [closed] on the cover screen, [OpenHomeRoute] unfolded.
 *
 * [closed] is upstream's home route and stays composed in both postures. Folding and unfolding
 * therefore never rebuilds it: its scroll position, open folders and hosted widgets are the same
 * objects before and after. Unfolded it is only hidden, and it comes back into view whenever
 * its app list is open, because the open screen uses that list as its own.
 *
 * Hidden means drawn at no opacity and deaf to touches, not left out of layout: a hosted widget
 * that stops being laid out loses its size and comes back with its content collapsed.
 */
@Composable
fun FoldHome(
    app: VictoriaApp,
    homeIntentTick: Int,
    favorites: List<FavoriteEntry>,
    appsByKey: Map<String, AppInfo>,
    onOpenSettings: () -> Unit,
    closed: @Composable () -> Unit,
) {
    val open = LocalConfiguration.current.smallestScreenWidthDp >= OPEN_MIN_WIDTH_DP
    val drawer = remember { FoldDrawer() }
    val showClosed = !open || drawer.listVisible

    CompositionLocalProvider(LocalFoldDrawer provides drawer) {
        Box(Modifier.fillMaxSize()) {
            Box(
                Modifier
                    .fillMaxSize()
                    .zIndex(if (showClosed) 1f else 0f)
                    .shownIf(showClosed),
            ) {
                closed()
            }
            if (open) {
                Box(
                    Modifier
                        .fillMaxSize()
                        .zIndex(if (showClosed) 0f else 1f)
                        .shownIf(!showClosed),
                ) {
                    OpenHomeRoute(
                        app = app,
                        homeIntentTick = homeIntentTick,
                        favorites = favorites,
                        appsByKey = appsByKey,
                        onOpenAllApps = { drawer.open(search = false) },
                        onOpenSearch = { drawer.open(search = true) },
                        onOpenSettings = onOpenSettings,
                    )
                }
            }
        }
    }
}

/** Invisible and untouchable unless [shown], but composed, measured and placed either way. */
private fun Modifier.shownIf(shown: Boolean): Modifier =
    if (shown) {
        this
    } else {
        this
            .graphicsLayer { alpha = 0f }
            .pointerInput(Unit) {
                awaitEachGesture {
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        event.changes.forEach { it.consume() }
                        if (event.changes.none { it.pressed }) break
                    }
                }
            }
    }
