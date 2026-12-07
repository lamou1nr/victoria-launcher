// SPDX-License-Identifier: GPL-3.0-or-later
package dev.victorialauncher.feed

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.FrameLayout
import android.widget.TextView
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Temporary, for opening the feed before any gesture is wired to it.
 *
 * A small pill at the bottom of the window that opens the feed when tapped and drags it in
 * under the finger when pulled to the right. The drag is the part worth having: it is the same
 * three calls the real swipe will make. While the Google app has not attached its overlay the
 * pill grows to say where the connection has got to, so a refusal can still be read off the
 * screen; once it has, it stays out of the way of what is on the home screen.
 *
 * It is a plain view laid over the Compose content rather than part of it, so that it touches
 * none of upstream's screens and can be deleted as one file.
 */
@SuppressLint("ViewConstructor", "SetTextI18n", "AppCompatCustomView")
internal class FeedProbe private constructor(
    context: Context,
    private val feed: FeedController,
) : TextView(context) {

    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private var downX = 0f
    private var dragging = false

    init {
        val density = resources.displayMetrics.density
        val horizontal = (14 * density).roundToInt()
        val vertical = (7 * density).roundToInt()
        setPadding(horizontal, vertical, horizontal, vertical)
        setTextColor(Color.WHITE)
        textSize = 12f
        gravity = Gravity.CENTER_HORIZONTAL
        background = GradientDrawable().apply {
            cornerRadius = 18 * density
            setColor(0xB3202124.toInt())
        }
        isClickable = true
        render()
    }

    fun render() {
        text = describe(feed.status, feed.progress)
    }

    @SuppressLint("ClickableViewAccessibility") // performClick is called for the tap below.
    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = event.rawX
                dragging = false
            }
            MotionEvent.ACTION_MOVE -> {
                val dx = event.rawX - downX
                if (!dragging && dx > slop) {
                    dragging = true
                    parent?.requestDisallowInterceptTouchEvent(true)
                    feed.client.startScroll()
                }
                if (dragging) {
                    val width = rootView.width.coerceAtLeast(1)
                    feed.client.scroll(((dx - slop) / width).coerceIn(0f, 1f))
                }
            }
            MotionEvent.ACTION_UP -> if (dragging) feed.client.endScroll() else performClick()
            MotionEvent.ACTION_CANCEL -> if (dragging) feed.client.endScroll()
        }
        return true
    }

    override fun performClick(): Boolean {
        super.performClick()
        feed.client.open(animate = true)
        return true
    }

    companion object {
        fun attach(activity: Activity, feed: FeedController) {
            val probe = FeedProbe(activity, feed)
            val density = activity.resources.displayMetrics.density
            val params = FrameLayout.LayoutParams(
                WRAP_CONTENT,
                WRAP_CONTENT,
                Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL,
            )
            activity.addContentView(probe, params)
            // Clear of the navigation bar, wherever the fold has put it.
            ViewCompat.setOnApplyWindowInsetsListener(probe) { view, insets ->
                val bottom = insets.getInsets(WindowInsetsCompat.Type.navigationBars()).bottom
                // Unfolded, the home screen has a taskbar along the bottom; sit above it.
                val open = view.resources.configuration.smallestScreenWidthDp >= 600
                params.bottomMargin = bottom + ((if (open) 84 else 12) * density).roundToInt()
                view.layoutParams = params
                insets
            }
            feed.onChange = { probe.render() }
        }

        private fun describe(status: FeedStatus, progress: Float): String {
            if (status.attached) return "Feed \u203A"
            val verdict = when {
                status.apiVersion == 0 -> "Google app has no overlay service"
                !status.bound -> "Not bound" + (status.error?.let { ": $it" } ?: "")
                !status.connected -> "Bound, waiting for the Google app" + (status.error?.let { ": $it" } ?: "")
                !status.windowSent -> "Connected, window not offered yet"
                status.serviceStatus == null -> "Window offered, no answer yet"
                else -> "Refused: Google app answered status ${status.serviceStatus}"
            }
            val facts = listOf(
                "api ${status.apiVersion}",
                if (status.bound) "bound" else "unbound",
                if (status.connected) "binder" else "no binder",
                if (status.windowSent) "offered" else "not offered",
                "status ${status.serviceStatus ?: "-"}",
                "scroll ${String.format(Locale.US, "%.2f", progress)}",
            ).joinToString(" · ")
            return "Feed test\n$verdict\n$facts"
        }
    }
}
