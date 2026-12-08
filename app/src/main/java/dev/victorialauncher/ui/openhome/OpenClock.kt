// SPDX-License-Identifier: GPL-3.0-or-later
package dev.victorialauncher.ui.openhome

import android.app.WallpaperColors
import android.app.WallpaperManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.annotation.RequiresApi
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat

/**
 * The open screen's colors. Fixed for now; they become settings of their own when the open
 * screen gets its theme.
 */
internal object OpenHomeColors {
    val Taskbar = Color(0xFF16222E)
    val TaskbarTile = Color(0xFF2A3644)
    val OnTaskbar = Color(0xFFFFFFFF)
    val OnTaskbarMuted = Color(0xFFC5D0DB)
    val Accent = Color(0xFFD9622B)

    /**
     * Near white and very slightly see-through, so a card sits on the wallpaper, not over it.
     * For cards the launcher draws itself; hosted widgets get no card.
     */
    val Card = Color(0xF2F8FBFD)

    /** Text drawn straight on the wallpaper, when the wallpaper is light enough for it. */
    val Ink = Color(0xFF16222E)
}

/** The large time and the date under it, drawn on the wallpaper itself. */
@Composable
internal fun OpenClock(time: String, date: String, darkText: Boolean, modifier: Modifier = Modifier) {
    val color = if (darkText) OpenHomeColors.Ink else Color.White
    // Light text gets a soft shadow so it holds on a busy wallpaper; dark text on a light
    // one needs none.
    val shadow = if (darkText) null else Shadow(Color(0x73000000), Offset(0f, 2f), 12f)
    Column(modifier) {
        Text(
            text = time,
            color = color,
            maxLines = 1,
            softWrap = false,
            style = TextStyle(
                fontSize = 88.sp,
                lineHeight = 92.sp,
                fontWeight = FontWeight.Medium,
                letterSpacing = (-2).sp,
                shadow = shadow,
            ),
        )
        Text(
            text = date,
            color = color,
            maxLines = 1,
            softWrap = false,
            style = TextStyle(fontSize = 24.sp, fontWeight = FontWeight.Medium, shadow = shadow),
        )
    }
}

/**
 * The current time, changing on the minute.
 *
 * From the system's own tick rather than a timer of ours: it is sent on the minute exactly, and
 * it also covers the clock being set and the time zone changing.
 */
@Composable
internal fun rememberNow(): Long {
    val context = LocalContext.current
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    DisposableEffect(context) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                now = System.currentTimeMillis()
            }
        }
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_TIME_TICK)
            addAction(Intent.ACTION_TIME_CHANGED)
            addAction(Intent.ACTION_TIMEZONE_CHANGED)
        }
        ContextCompat.registerReceiver(context, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        now = System.currentTimeMillis()
        onDispose { context.unregisterReceiver(receiver) }
    }
    return now
}

/**
 * Whether the wallpaper is light enough for dark text, as the system judges it.
 *
 * The answer only exists from Android 12 on. Before that, and whenever the system has no
 * answer, the text is light with a shadow, which reads on anything.
 */
@Composable
internal fun wallpaperTakesDarkText(): Boolean {
    val context = LocalContext.current
    var dark by remember { mutableStateOf(false) }
    DisposableEffect(context) {
        val stop: () -> Unit = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val watch = WallpaperWatch(context) { dark = it }
            ({ watch.stop() })
        } else {
            ({ })
        }
        onDispose { stop() }
    }
    return dark
}

/** Follows the system wallpaper's verdict on dark text, from now until [stop]. */
@RequiresApi(Build.VERSION_CODES.S)
private class WallpaperWatch(context: Context, private val onChange: (Boolean) -> Unit) {

    private val manager = WallpaperManager.getInstance(context)

    private val listener = WallpaperManager.OnColorsChangedListener { colors, which ->
        if (which and WallpaperManager.FLAG_SYSTEM != 0) onChange(takesDark(colors))
    }

    init {
        // Asking can fail on a device with no wallpaper service; the answer then stays no.
        runCatching {
            onChange(takesDark(manager.getWallpaperColors(WallpaperManager.FLAG_SYSTEM)))
            manager.addOnColorsChangedListener(listener, Handler(Looper.getMainLooper()))
        }
    }

    fun stop() {
        runCatching { manager.removeOnColorsChangedListener(listener) }
    }

    private fun takesDark(colors: WallpaperColors?): Boolean =
        colors != null && colors.colorHints and WallpaperColors.HINT_SUPPORTS_DARK_TEXT != 0
}
