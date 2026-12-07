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
 * Temporary, for proving the feed works before any gesture is wired to it.
 *
 * A chip at the top of the window that says where the connection to the Google app has got
 * to, opens the feed when tapped, and drags it in under the finger when pulled to the right.
 * The drag is the part worth proving: it is the same three calls the real swipe will make.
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
        val vertical = (10 * density).roundToInt()
        setPadding(horizontal, vertical, horizontal, vertical)
        setTextColor(Color.WHITE)
        textSize = 12f
        gravity = Gravity.CENTER_HORIZONTAL
        background = GradientDrawable().apply {
            cornerRadius = 18 * density
            setColor(0xE6202124.toInt())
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
                Gravity.TOP or Gravity.CENTER_HORIZONTAL,
            )
            activity.addContentView(probe, params)
            // Below the status bar and the cutout, wherever the fold has put them.
            ViewCompat.setOnApplyWindowInsetsListener(probe) { view, insets ->
                val top = insets.getInsets(
                    WindowInsetsCompat.Type.statusBars() or WindowInsetsCompat.Type.displayCutout(),
                ).top
                params.topMargin = top + (8 * density).roundToInt()
                view.layoutParams = params
                insets
            }
            feed.onChange = { probe.render() }
        }

        private fun describe(status: FeedStatus, progress: Float): String {
            val verdict = when {
                status.apiVersion == 0 -> "Google app has no overlay service"
                !status.bound -> "Not bound" + (status.error?.let { ": $it" } ?: "")
                !status.connected -> "Bound, waiting for the Google app" + (status.error?.let { ": $it" } ?: "")
                !status.windowSent -> "Connected, window not offered yet"
                status.serviceStatus == null -> "Window offered, no answer yet"
                !status.attached -> "Refused: Google app answered status ${status.serviceStatus}"
                else -> "READY: tap, or drag this right"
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
