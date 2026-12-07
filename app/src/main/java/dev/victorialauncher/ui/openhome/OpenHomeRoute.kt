// SPDX-License-Identifier: GPL-3.0-or-later
package dev.victorialauncher.ui.openhome

import android.app.Activity
import android.appwidget.AppWidgetManager
import android.content.Intent
import android.text.format.DateFormat
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import dev.victorialauncher.R
import dev.victorialauncher.VictoriaApp
import dev.victorialauncher.data.AppInfo
import dev.victorialauncher.data.EntryKind
import dev.victorialauncher.ui.common.TouchAnchoredMenu
import dev.victorialauncher.ui.home.FavoriteEntry
import dev.victorialauncher.widget.WidgetPage
import dev.victorialauncher.widget.WidgetPickerActivity
import java.text.SimpleDateFormat
import java.util.Date
import kotlinx.coroutines.launch

/** How many favorites the taskbar starts out with. */
private const val SEEDED_PINS = 6

/** The gap around a card, so neighbors in the grid do not touch. */
private val CARD_GAP = 8.dp

/** The card's own border between its edge and the widget drawn in it. */
private val CARD_INSET = 10.dp

private val CARD_SHAPE = RoundedCornerShape(28.dp)

/**
 * The home screen of the unfolded phone: the wallpaper, a clock, widgets on a grid of cells,
 * and a taskbar along the bottom.
 *
 * There is no strip of letters, no pages of icons and no drawer to pull up here. Apps are
 * reached from the taskbar, whose first two buttons open upstream's own app list and search.
 * A cell with nothing in it draws nothing, so the wallpaper is what fills the screen.
 */
@Composable
internal fun OpenHomeRoute(
    app: VictoriaApp,
    homeIntentTick: Int,
    favorites: List<FavoriteEntry>,
    appsByKey: Map<String, AppInfo>,
    onOpenAllApps: () -> Unit,
    onOpenSearch: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val store = remember { OpenHomeStore(context) }

    val widgets by store.widgets.collectAsState(initial = emptyList())
    val pinnedState by store.pinned.collectAsState(initial = null)

    // The first time the open screen is seen, the taskbar takes the apps already chosen as
    // favorites. Waited for rather than done at once: the favorites arrive after the app list
    // has loaded, and an empty answer would otherwise be recorded as the choice.
    LaunchedEffect(pinnedState, favorites) {
        val state = pinnedState ?: return@LaunchedEffect
        if (state.seeded) return@LaunchedEffect
        val keys = favorites
            .filterIsInstance<FavoriteEntry.App>()
            .map { it.app }
            .filter { it.pinnable }
            .map { it.key }
            .take(SEEDED_PINS)
        if (keys.isNotEmpty()) store.seedPinned(keys)
    }
    val pinnedKeys = pinnedState?.keys.orEmpty()
    val pinnedApps = remember(pinnedKeys, appsByKey) { pinnedKeys.mapNotNull { appsByKey[it] } }

    // One cell's size as last laid out, for turning a new widget's wanted size into cells.
    var cellSize by remember { mutableStateOf(DpSize(130.dp, 120.dp)) }

    val widgetPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        val id = result.data?.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, -1) ?: -1
        if (result.resultCode != Activity.RESULT_OK || id <= 0) return@rememberLauncherForActivityResult
        val info = AppWidgetManager.getInstance(context).getAppWidgetInfo(id)
        // What the widget asks for, plus the card drawn around it.
        val frame = (CARD_GAP + CARD_INSET) * 2
        val wantWidth = with(density) { (info?.minWidth ?: 0).toDp() } + frame
        val wantHeight = with(density) { (info?.minHeight ?: 0).toDp() } + frame
        val cols = spanFor(wantWidth.value, cellSize.width.value, GRID_COLUMNS).coerceAtLeast(2)
        val rows = spanFor(wantHeight.value, cellSize.height.value, GRID_ROWS)
        // Smaller if that is all the room there is: a widget that is too small can be seen
        // and removed, and one that was never placed is only a puzzle.
        val sizes = listOf(cols to rows, 2 to 2, 2 to 1, 1 to 1).distinct()
        scope.launch {
            if (!store.placeWidget(id, sizes)) {
                // Given back, or its provider goes on updating a widget nobody can see.
                runCatching { app.widgetHost.deleteAppWidgetId(id) }
                Toast.makeText(context, R.string.fold_no_room, Toast.LENGTH_SHORT).show()
            }
        }
    }

    var spaceMenuOpen by remember { mutableStateOf(false) }
    var spaceMenuOffset by remember { mutableStateOf(DpOffset.Zero) }
    var widgetMenuId by remember { mutableIntStateOf(-1) }
    var widgetMenuOffset by remember { mutableStateOf(DpOffset.Zero) }
    var choosingPinned by remember { mutableStateOf(false) }

    // HOME puts the screen back as it is at rest.
    LaunchedEffect(homeIntentTick) {
        if (homeIntentTick > 0) {
            spaceMenuOpen = false
            widgetMenuId = -1
            choosingPinned = false
        }
    }

    val now = rememberNow()
    val locale = LocalConfiguration.current.locales[0]
    val clock = remember(now, locale) {
        val twentyFour = DateFormat.is24HourFormat(context)
        val at = Date(now)
        fun best(skeleton: String) =
            SimpleDateFormat(DateFormat.getBestDateTimePattern(locale, skeleton), locale).format(at)
        ClockText(
            large = SimpleDateFormat(if (twentyFour) "H:mm" else "h:mm", locale).format(at),
            small = SimpleDateFormat(if (twentyFour) "H:mm" else "h:mm a", locale).format(at),
            longDate = best("EEEEMMMMd"),
            shortDate = best("EEEMMMd"),
        )
    }
    val darkText = wallpaperTakesDarkText()

    Box(
        modifier = Modifier
            .fillMaxSize()
            // The whole screen, so a long press on bare wallpaper is heard, and so no touch
            // falls through to the closed home screen kept hidden underneath.
            .pointerInput(Unit) {
                detectTapGestures(
                    onLongPress = { at ->
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        spaceMenuOffset = with(density) { DpOffset(at.x.toDp(), at.y.toDp()) }
                        spaceMenuOpen = true
                    },
                )
            },
    ) {
        Column(Modifier.fillMaxSize()) {
            BoxWithConstraints(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .windowInsetsPadding(
                        WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal),
                    )
                    .padding(horizontal = 16.dp, vertical = 12.dp),
            ) {
                val cellWidth: Dp = maxWidth / GRID_COLUMNS
                val cellHeight: Dp = maxHeight / GRID_ROWS
                SideEffect { cellSize = DpSize(cellWidth, cellHeight) }

                OpenClock(
                    time = clock.large,
                    date = clock.longDate,
                    darkText = darkText,
                    modifier = Modifier
                        .offset(cellWidth * CLOCK_CELLS.col, cellHeight * CLOCK_CELLS.row)
                        .padding(CARD_GAP),
                )

                widgets.forEach { widget ->
                    key(widget.id) {
                        val cell = widget.cell
                        Box(
                            modifier = Modifier
                                .offset(cellWidth * cell.col, cellHeight * cell.row)
                                .size(cellWidth * cell.cols, cellHeight * cell.rows)
                                .padding(CARD_GAP),
                        ) {
                            fun openMenu(x: Dp, y: Dp) {
                                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                widgetMenuOffset = DpOffset(x, y)
                                widgetMenuId = widget.id
                            }
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .shadow(4.dp, CARD_SHAPE, ambientColor = Color.Black, spotColor = Color.Black)
                                    .background(OpenHomeColors.Card)
                                    // The card's border belongs to the widget too.
                                    .pointerInput(widget.id) {
                                        detectTapGestures(
                                            onLongPress = { at -> openMenu(at.x.toDp(), at.y.toDp()) },
                                        )
                                    }
                                    .padding(CARD_INSET),
                            ) {
                                WidgetPage(
                                    widgetId = widget.id,
                                    onPressAndHold = { x, y ->
                                        with(density) { openMenu(x.toDp() + CARD_INSET, y.toDp() + CARD_INSET) }
                                    },
                                )
                            }
                            TouchAnchoredMenu(
                                expanded = widgetMenuId == widget.id,
                                offset = widgetMenuOffset,
                                onDismissRequest = { widgetMenuId = -1 },
                            ) {
                                val configure = remember(widget.id) {
                                    AppWidgetManager.getInstance(context).getAppWidgetInfo(widget.id)?.configure
                                }
                                if (configure != null) {
                                    DropdownMenuItem(
                                        text = { Text(stringResource(R.string.fold_widget_settings)) },
                                        onClick = {
                                            widgetMenuId = -1
                                            // Through the host, which may start a configuration
                                            // screen that is not open to other apps.
                                            (context as? Activity)?.let { activity ->
                                                runCatching {
                                                    app.widgetHost.startAppWidgetConfigureActivityForResult(
                                                        activity, widget.id, 0, 0, null,
                                                    )
                                                }
                                            }
                                        },
                                    )
                                }
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.fold_remove_widget)) },
                                    onClick = {
                                        widgetMenuId = -1
                                        scope.launch {
                                            runCatching { app.widgetHost.deleteAppWidgetId(widget.id) }
                                            store.removeWidget(widget.id)
                                        }
                                    },
                                )
                            }
                        }
                    }
                }
            }

            OpenTaskbar(
                pinned = pinnedApps,
                labelFor = { it.label },
                time = clock.small,
                date = clock.shortDate,
                onAllApps = onOpenAllApps,
                onSearch = onOpenSearch,
                onLaunch = { app.appRepository.launch(it) },
                onUnpin = { unpinned ->
                    scope.launch { store.setPinned(pinnedKeys - unpinned.key) }
                },
                onChoosePinned = { choosingPinned = true },
            )
        }

        TouchAnchoredMenu(
            expanded = spaceMenuOpen,
            offset = spaceMenuOffset,
            onDismissRequest = { spaceMenuOpen = false },
        ) {
            DropdownMenuItem(
                text = { Text(stringResource(R.string.fold_add_widget)) },
                onClick = {
                    spaceMenuOpen = false
                    widgetPicker.launch(Intent(context, WidgetPickerActivity::class.java))
                },
            )
            DropdownMenuItem(
                text = { Text(stringResource(R.string.fold_pinned_apps)) },
                onClick = {
                    spaceMenuOpen = false
                    choosingPinned = true
                },
            )
            DropdownMenuItem(
                text = { Text(stringResource(R.string.fold_launcher_settings)) },
                onClick = {
                    spaceMenuOpen = false
                    onOpenSettings()
                },
            )
        }

        if (choosingPinned) {
            PinnedAppsDialog(
                apps = appsByKey.values,
                pinned = pinnedKeys,
                onDone = { keys ->
                    choosingPinned = false
                    scope.launch { store.setPinned(keys) }
                },
                onDismiss = { choosingPinned = false },
            )
        }
    }
}

/** The four pieces of text the open screen shows for one moment in time. */
private data class ClockText(
    val large: String,
    val small: String,
    val longDate: String,
    val shortDate: String,
)

/** Whether an entry can sit in the taskbar: an app, and not one from the private space. */
internal val AppInfo.pinnable: Boolean
    get() = kind == EntryKind.APP && !privateProfile
