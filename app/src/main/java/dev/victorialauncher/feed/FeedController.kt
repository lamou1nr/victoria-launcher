// SPDX-License-Identifier: GPL-3.0-or-later
package dev.victorialauncher.feed

import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.res.Configuration
import android.view.View
import androidx.activity.ComponentActivity
import androidx.core.util.Consumer
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner

/**
 * Ties a [FeedClient] to an activity without the activity having to forward anything.
 *
 * Everything the client needs to hear about is something `ComponentActivity` already lets an
 * outsider listen for, so the whole feed costs the activity one line. That matters here more
 * than it usually would: `MainActivity` is upstream's file and changes most days.
 */
class FeedController private constructor(private val activity: ComponentActivity) :
    DefaultLifecycleObserver,
    FeedClient.Listener,
    View.OnAttachStateChangeListener {

    val client = FeedClient(activity, this)

    var status: FeedStatus = client.status
        private set

    /** 0 on the home screen, 1 with the feed fully over it. */
    var progress: Float = 0f
        private set

    /** Called on the main thread whenever [status] or [progress] changes. */
    var onChange: (() -> Unit)? = null

    private val configurationChanged = Consumer<Configuration> { client.onConfigurationChanged() }

    /** HOME pressed while the feed is over the home screen means "back to the home screen". */
    private val newIntent = Consumer<Intent> { intent ->
        if (intent.action == Intent.ACTION_MAIN && intent.hasCategory(Intent.CATEGORY_HOME)) {
            client.close(animate = true)
        }
    }

    private fun start() {
        activity.lifecycle.addObserver(this)
        activity.addOnConfigurationChangedListener(configurationChanged)
        activity.addOnNewIntentListener(newIntent)
        val decor = activity.window.decorView
        decor.addOnAttachStateChangeListener(this)
        if (decor.isAttachedToWindow) client.onAttachedToWindow()
    }

    override fun onStart(owner: LifecycleOwner) = client.onStart()
    override fun onResume(owner: LifecycleOwner) = client.onResume()
    override fun onPause(owner: LifecycleOwner) = client.onPause()
    override fun onStop(owner: LifecycleOwner) = client.onStop()

    override fun onDestroy(owner: LifecycleOwner) {
        activity.removeOnConfigurationChangedListener(configurationChanged)
        activity.removeOnNewIntentListener(newIntent)
        activity.window.decorView.removeOnAttachStateChangeListener(this)
        onChange = null
        client.onDestroy()
    }

    override fun onViewAttachedToWindow(v: View) = client.onAttachedToWindow()
    override fun onViewDetachedFromWindow(v: View) = client.onDetachedFromWindow()

    override fun onFeedStatus(status: FeedStatus) {
        this.status = status
        if (!status.attached) progress = 0f
        onChange?.invoke()
    }

    override fun onFeedScroll(progress: Float) {
        this.progress = progress
        onChange?.invoke()
    }

    companion object {
        /**
         * Call once, at the end of `onCreate`. Returns null on a build the Google app would
         * refuse anyway, which is every build that is neither debuggable nor a system app.
         */
        fun install(activity: ComponentActivity): FeedController? {
            if (!FeedClient.isAvailable(activity)) return null
            val controller = FeedController(activity)
            controller.start()
            // Phase 0 only: something to press, and somewhere to read what came back. The real
            // gesture replaces it.
            if (activity.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0) {
                FeedProbe.attach(activity, controller)
            }
            return controller
        }
    }
}
