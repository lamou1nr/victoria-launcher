// SPDX-License-Identifier: GPL-3.0-or-later
package dev.victorialauncher.ui.openhome

import android.appwidget.AppWidgetHostView
import android.appwidget.AppWidgetManager
import android.graphics.Outline
import android.os.Build
import android.os.Bundle
import android.util.SizeF
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.viewinterop.AndroidView
import dev.victorialauncher.R
import dev.victorialauncher.VictoriaApp
import dev.victorialauncher.widget.LongPressFrameLayout

/**
 * One hosted widget on the open screen, with its corners rounded.
 *
 * The closed screen's WidgetPage is not reused here because the rounding has to reach inside
 * the hosted view. A widget is free to be smaller than the cells it was given, and many are:
 * they stop at a height of their own and sit in the middle. Cutting the corners of the cells
 * then rounds empty space and leaves the widget's own panel square. So the corners are cut on
 * the widget's background view itself, the way the stock launcher does it.
 *
 * The long press is handled as WidgetPage handles it; see the notes there for why the widget
 * is never bound a second time.
 */
@Composable
internal fun OpenHostedWidget(
    widgetId: Int,
    cornerRadius: Dp,
    onPressAndHold: (x: Float, y: Float) -> Unit,
) {
    val context = LocalContext.current
    val app = context.applicationContext as VictoriaApp
    val manager = remember { AppWidgetManager.getInstance(context) }
    val info = remember(widgetId) { if (widgetId > 0) manager.getAppWidgetInfo(widgetId) else null }

    if (info == null) {
        // The widget's app is gone. Something must still take the long press, or there is no
        // way to remove what is left.
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.35f))
                .pointerInput(widgetId) {
                    detectTapGestures(onLongPress = { at -> onPressAndHold(at.x, at.y) })
                },
            contentAlignment = Alignment.Center,
        ) {
            Text(stringResource(R.string.widget_unavailable), color = Color.White.copy(alpha = 0.8f))
        }
        return
    }

    val density = LocalDensity.current
    val radiusPx = with(density) { cornerRadius.toPx() }
    var sizeDp by remember { mutableStateOf(SizeF(0f, 0f)) }
    var toldSizeDp by remember(widgetId) { mutableStateOf(SizeF(0f, 0f)) }

    AndroidView(
        modifier = Modifier
            .fillMaxSize()
            .onSizeChanged { size ->
                sizeDp = with(density) { SizeF(size.width.toDp().value, size.height.toDp().value) }
            },
        factory = { viewContext ->
            // A widget is drawn by code from another app. If that throws, an empty place on
            // the grid is better than a home screen that will not start.
            val hostView = runCatching { app.widgetHost.createView(viewContext, widgetId, info) }.getOrNull()
            LongPressFrameLayout(viewContext).apply {
                if (hostView != null) {
                    // The system pads a hosted widget, and on a screen this wide unevenly:
                    // 12dp at the sides, 4dp above and 20dp below. The grid already keeps
                    // widgets apart, and a widget drawn for the full size it is told was cut
                    // off by that padding. So none of it, as on the stock launcher.
                    hostView.setPadding(0, 0, 0, 0)
                    addView(hostView)
                    keepCornersRounded(hostView, radiusPx)
                }
                onLongPress = { x, y -> onPressAndHold(x, y) }
            }
        },
        update = { container ->
            val hostView = container.getChildAt(0) as? AppWidgetHostView
            if (hostView != null && sizeDp.width > 0f && sizeDp.height > 0f && sizeDp != toldSizeDp) {
                toldSizeDp = sizeDp
                tellSize(manager, widgetId, sizeDp)
            }
            container.onLongPress = { x, y -> onPressAndHold(x, y) }
        },
    )
}

/**
 * Tells the widget the size it is drawn at, which it picks its layout by.
 *
 * Written to the widget's options directly. The host view's own call for this takes the
 * system's padding off the size first, and that padding is not used here. The widget's other
 * options are kept: a bundle with only the size in it would replace them all.
 */
private fun tellSize(manager: AppWidgetManager, widgetId: Int, sizeDp: SizeF) {
    runCatching {
        val options = Bundle(manager.getAppWidgetOptions(widgetId) ?: Bundle())
        val width = sizeDp.width.toInt()
        val height = sizeDp.height.toInt()
        options.putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, width)
        options.putInt(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH, width)
        options.putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, height)
        options.putInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, height)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            options.putParcelableArrayList(AppWidgetManager.OPTION_APPWIDGET_SIZES, arrayListOf(sizeDp))
        }
        manager.updateAppWidgetOptions(widgetId, options)
    }
}

/**
 * Rounds the widget's background now and after every later layout. A widget replaces its
 * views when it changes layout, and the new ones arrive square.
 */
private fun keepCornersRounded(hostView: AppWidgetHostView, radiusPx: Float) {
    val provider = object : ViewOutlineProvider() {
        override fun getOutline(view: View, outline: Outline) {
            outline.setRoundRect(0, 0, view.width, view.height, radiusPx)
        }
    }
    fun round() {
        val background = widgetBackground(hostView) ?: return
        if (background.outlineProvider !== provider) background.outlineProvider = provider
        if (!background.clipToOutline) background.clipToOutline = true
    }
    hostView.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> round() }
    round()
}

/**
 * The view that carries the widget's background.
 *
 * A widget written for Android 12 names it, with the id android.R.id.background. Otherwise it
 * is looked for from the outside in: the first view that draws a background of its own, going
 * down through wrappers that hold nothing but one child. Failing that, the outermost view.
 */
private fun widgetBackground(hostView: AppWidgetHostView): View? {
    val named = ArrayList<View>()
    fun collect(view: View) {
        if (view.id == android.R.id.background) named.add(view)
        if (view is ViewGroup) for (i in 0 until view.childCount) collect(view.getChildAt(i))
    }
    for (i in 0 until hostView.childCount) collect(hostView.getChildAt(i))
    if (named.size == 1) return named[0]

    val root = hostView.getChildAt(0) ?: return null
    var view = root
    while (view.background == null && view is ViewGroup) {
        var only: View? = null
        var visible = 0
        for (i in 0 until view.childCount) {
            val child = view.getChildAt(i)
            if (child.visibility == View.VISIBLE) {
                visible++
                only = child
            }
        }
        if (visible != 1 || only == null) break
        view = only
    }
    return if (view.background != null) view else root
}
