// SPDX-License-Identifier: GPL-3.0-or-later
//
// The client for the Google app's launcher overlay, which is what serves the Discover feed.
//
// Ported to Kotlin from Lawnchair (https://github.com/LawnchairLauncher/lawnchair, branch
// 16-dev, commit 7377975f, Apache License 2.0, copyright The Android Open Source Project and
// Lawnchair): LauncherClient, BaseClientService and LauncherClientService in
// lawnchair/src/com/google/android/libraries/launcherclient/. The calls, their order, the
// option bits and the two bindings are the reference's. Left out: its bridge app for builds
// that are not debuggable, voice search, and a window-shift message nothing sends. Added: the
// status that is reported back, so a refusal can be read rather than guessed at. A copy of the
// Apache License is in LICENSES/Apache-2.0.txt.
package dev.victorialauncher.feed

import android.annotation.SuppressLint
import android.app.Activity
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.ServiceConnection
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PatternMatcher
import android.os.Process
import android.os.RemoteException
import android.os.SystemClock
import android.util.Log
import android.view.WindowManager
import androidx.core.content.ContextCompat
import com.google.android.libraries.launcherclient.ILauncherOverlay
import com.google.android.libraries.launcherclient.ILauncherOverlayCallback
import java.lang.ref.WeakReference

private const val TAG = "FeedClient"
private const val GOOGLE_APP = "com.google.android.googlequicksearchbox"
private const val OVERLAY_ACTION = "com.android.launcher3.WINDOW_OVERLAY"

/** The client version this speaks, and the newest service version it knows how to talk to. */
private const val CLIENT_VERSION = 7
private const val CLIENT_SERVICE_VERSION = 9

/** `client_options`: the feed itself, then the three the reference always sets with it. */
private const val OPTIONS = 1 or 2 or 4 or 8

private const val STATE_STARTED = 1
private const val STATE_RESUMED = 2

/** Set in `overlayStatusChanged` once the Google app has put its overlay on the window. */
private const val STATUS_ATTACHED = 1

/**
 * Where the connection has got to, kept as separate facts so that a failure can be reported
 * as what actually happened.
 *
 * @property available this build may ask at all: the Google app serves only system apps and
 *   debuggable ones.
 * @property apiVersion the `service.api.version` the Google app declares, 0 when it has no
 *   overlay service to resolve.
 * @property bound `bindService` returned true for both bindings.
 * @property connected the Google app handed back its overlay binder.
 * @property windowSent this window was offered to the overlay.
 * @property serviceStatus the last `overlayStatusChanged` value, null until one arrives.
 * @property error the last thing that went wrong, in the system's own words.
 */
data class FeedStatus(
    val available: Boolean = false,
    val apiVersion: Int = 0,
    val bound: Boolean = false,
    val connected: Boolean = false,
    val windowSent: Boolean = false,
    val serviceStatus: Int? = null,
    val error: String? = null,
) {
    /** The overlay is on the window and will follow a scroll. */
    val attached: Boolean get() = (serviceStatus ?: 0) and STATUS_ATTACHED != 0
}

class FeedClient(private val activity: Activity, private val listener: Listener) {

    interface Listener {
        fun onFeedStatus(status: FeedStatus)

        /** 0 is the home screen, 1 is the feed fully over it. */
        fun onFeedScroll(progress: Float)
    }

    private val appContext = activity.applicationContext
    private val available = isAvailable(activity)
    private var apiVersion = 0

    private var overlay: ILauncherOverlay? = null
    private var layoutParams: WindowManager.LayoutParams? = null
    private var callback: Callback? = null
    private var activityState = 0
    private var serviceStatus: Int? = null
    private var windowSent = false
    private var error: String? = null
    private var destroyed = false

    /**
     * A second binding that does nothing but exist while the activity is started.
     *
     * The binding that carries the overlay waives its priority so that it can outlive the
     * activity without pinning the Google app in memory. This one is what keeps the Google app
     * at the launcher's own priority while the home screen is actually showing.
     */
    private val priorityConnection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName, service: IBinder) = Unit
        override fun onServiceDisconnected(name: ComponentName) = Unit
    }
    private var priorityBound = false

    /** The Google app updating itself replaces the service, and the old binder with it. */
    private val googleAppChanged = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = reconnect()
    }

    init {
        if (available) {
            OverlayService.client = WeakReference(this)
            overlay = OverlayService.overlay
            val filter = IntentFilter(Intent.ACTION_PACKAGE_ADDED).apply {
                addDataScheme("package")
                addDataSchemeSpecificPart(GOOGLE_APP, PatternMatcher.PATTERN_LITERAL)
            }
            ContextCompat.registerReceiver(activity, googleAppChanged, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
            apiVersion = loadApiVersion()
        }
    }

    val status: FeedStatus
        get() = FeedStatus(
            available = available,
            apiVersion = apiVersion,
            bound = OverlayService.bound && priorityBound,
            connected = overlay != null,
            windowSent = windowSent,
            serviceStatus = serviceStatus,
            error = error ?: OverlayService.error,
        )

    fun onStart() {
        if (destroyed || !available) return
        OverlayService.setStopped(false)
        connect()
        activityState = activityState or STATE_STARTED
        sendActivityState(resumeChanged = false)
    }

    fun onResume() {
        if (destroyed || !available) return
        activityState = activityState or STATE_RESUMED
        sendActivityState(resumeChanged = true)
    }

    fun onPause() {
        if (destroyed || !available) return
        activityState = activityState and STATE_RESUMED.inv()
        sendActivityState(resumeChanged = true)
    }

    fun onStop() {
        if (destroyed || !available) return
        OverlayService.setStopped(true)
        unbindPriority()
        activityState = activityState and STATE_STARTED.inv()
        sendActivityState(resumeChanged = false)
        publish()
    }

    fun onDestroy() {
        if (destroyed) return
        destroyed = true
        if (!available) return
        try {
            activity.unregisterReceiver(googleAppChanged)
        } catch (e: IllegalArgumentException) {
            // Never registered, or already gone with the activity.
        }
        callback?.destroy()
        callback = null
        if (OverlayService.client?.get() === this) OverlayService.client = null
        unbindPriority()
    }

    /** The window has its token only once the decor view is attached; before that there is nothing to offer. */
    fun onAttachedToWindow() {
        if (destroyed || !available) return
        if (overlay == null) overlay = OverlayService.overlay
        setLayoutParams(activity.window.attributes)
    }

    fun onDetachedFromWindow() {
        if (destroyed || !available) return
        setLayoutParams(null)
    }

    /** The overlay lays itself out from the configuration it was given, so a fold has to be told. */
    fun onConfigurationChanged() {
        if (destroyed || !available) return
        if (layoutParams != null && apiVersion >= 7) exchangeConfig()
    }

    /** A finger has started dragging the feed in. Follow with [scroll], finish with [endScroll]. */
    fun startScroll() = call { it.startScroll() }

    fun scroll(progress: Float) = call { it.onScroll(progress) }

    /** The finger is up; the overlay settles open or closed by itself. */
    fun endScroll() = call { it.endScroll() }

    fun open(animate: Boolean = true) = call { it.openOverlay(if (animate) 1 else 0) }

    fun close(animate: Boolean = true) = call { it.closeOverlay(if (animate) 1 else 0) }

    fun reconnect() {
        if (destroyed || !available) return
        unbindPriority()
        OverlayService.disconnect()
        apiVersion = loadApiVersion()
        if (activityState and STATE_STARTED != 0) connect()
        publish()
    }

    private fun connect() {
        error = null
        val service = OverlayService.connect(appContext)
        if (!priorityBound) {
            priorityBound = bindOverlay(
                activity,
                priorityConnection,
                Context.BIND_AUTO_CREATE or Context.BIND_IMPORTANT,
            ) { error = it }
        }
        if (!service || !priorityBound) serviceStatus = null
        publish()
    }

    private fun unbindPriority() {
        if (!priorityBound) return
        priorityBound = false
        try {
            activity.unbindService(priorityConnection)
        } catch (e: IllegalArgumentException) {
            // The system had already dropped it.
        }
    }

    private fun setLayoutParams(params: WindowManager.LayoutParams?) {
        if (layoutParams === params) return
        layoutParams = params
        if (params != null) {
            exchangeConfig()
        } else {
            call { it.windowDetached(activity.isChangingConfigurations) }
            overlay = null
            windowSent = false
            serviceStatus = null
            publish()
        }
    }

    /** Offers this window to the overlay, along with what the overlay needs to lay itself out. */
    private fun exchangeConfig() {
        val overlay = overlay ?: return
        val params = layoutParams ?: return
        try {
            val callback = callback ?: Callback().also { callback = it }
            callback.client = this
            if (apiVersion < 3) {
                overlay.windowAttached(params, callback, OPTIONS)
            } else {
                val bundle = Bundle().apply {
                    putParcelable("layout_params", params)
                    putParcelable("configuration", activity.resources.configuration)
                    putInt("client_options", OPTIONS)
                }
                overlay.windowAttached2(bundle, callback)
            }
            windowSent = true
            if (apiVersion >= 4) {
                overlay.setActivityState(activityState)
            } else if (activityState and STATE_RESUMED != 0) {
                overlay.onResume()
            } else {
                overlay.onPause()
            }
        } catch (e: RemoteException) {
            error = "windowAttached: $e"
            Log.w(TAG, "Could not attach the window to the overlay", e)
        }
        publish()
    }

    private fun sendActivityState(resumeChanged: Boolean) {
        if (layoutParams == null) return
        call {
            when {
                apiVersion >= 4 -> it.setActivityState(activityState)
                !resumeChanged -> Unit
                activityState and STATE_RESUMED != 0 -> it.onResume()
                else -> it.onPause()
            }
        }
    }

    private inline fun call(block: (ILauncherOverlay) -> Unit) {
        val overlay = overlay ?: return
        try {
            block(overlay)
        } catch (e: RemoteException) {
            Log.w(TAG, "The overlay did not take the call", e)
        }
    }

    internal fun setOverlay(value: ILauncherOverlay?) {
        overlay = value
        if (value == null) {
            windowSent = false
            serviceStatus = null
            publish()
        } else if (layoutParams != null) {
            exchangeConfig()
        } else {
            publish()
        }
    }

    private fun statusChanged(status: Int) {
        if (serviceStatus == status) return
        serviceStatus = status
        publish()
    }

    private fun scrollChanged(progress: Float) {
        if ((serviceStatus ?: 0) and STATUS_ATTACHED != 0) listener.onFeedScroll(progress)
    }

    internal fun publish() {
        if (!destroyed) listener.onFeedStatus(status)
    }

    private fun loadApiVersion(): Int {
        val info = activity.packageManager.resolveService(overlayIntent(activity), PackageManager.GET_META_DATA)
            ?: return 0
        return info.serviceInfo?.metaData?.getInt("service.api.version", 1) ?: 1
    }

    /**
     * What the Google app calls back on, from a binder thread.
     *
     * Its reference to the client can be dropped, because the Google app keeps its end of
     * this for as long as it likes and would otherwise keep the activity along with it.
     */
    private class Callback : ILauncherOverlayCallback.Stub() {
        @Volatile
        var client: FeedClient? = null
        private val main = Handler(Looper.getMainLooper())
        private val scrollToken = Any()

        override fun overlayScrollChanged(progress: Float) {
            // Only the newest position is worth delivering.
            main.removeCallbacksAndMessages(scrollToken)
            main.postAtTime({ client?.scrollChanged(progress) }, scrollToken, SystemClock.uptimeMillis())
        }

        override fun overlayStatusChanged(status: Int) {
            main.post { client?.statusChanged(status) }
        }

        fun destroy() {
            client = null
            main.removeCallbacksAndMessages(null)
        }
    }

    companion object {
        /** The Google app refuses everything that is neither a system app nor debuggable. */
        fun isAvailable(context: Context): Boolean =
            context.applicationInfo.flags and
                (ApplicationInfo.FLAG_DEBUGGABLE or ApplicationInfo.FLAG_SYSTEM) != 0
    }
}

/**
 * The binding that carries the overlay itself.
 *
 * It belongs to the process rather than to an activity, so the overlay is still there for the
 * next activity when one is recreated. It lets go only once the activity has stopped and the
 * Google app has gone away of its own accord, so that it never restarts the Google app from
 * the background.
 *
 * The context it keeps is only ever the application's, which lives exactly as long as this
 * object does, so there is nothing for it to leak.
 */
@SuppressLint("StaticFieldLeak")
private object OverlayService : ServiceConnection {
    var overlay: ILauncherOverlay? = null
        private set
    var client: WeakReference<FeedClient>? = null
    var error: String? = null
        private set
    var bound = false
        private set

    private var boundContext: Context? = null
    private var stopped = false

    fun connect(appContext: Context): Boolean {
        if (!bound) {
            error = null
            bound = bindOverlay(
                appContext,
                this,
                Context.BIND_AUTO_CREATE or Context.BIND_WAIVE_PRIORITY,
            ) { error = it }
            boundContext = if (bound) appContext else null
        }
        return bound
    }

    fun disconnect() {
        unbind()
        setOverlay(null)
    }

    fun setStopped(value: Boolean) {
        stopped = value
        cleanUp()
    }

    override fun onServiceConnected(name: ComponentName, service: IBinder) {
        setOverlay(ILauncherOverlay.Stub.asInterface(service))
    }

    override fun onServiceDisconnected(name: ComponentName) {
        setOverlay(null)
        cleanUp()
    }

    override fun onBindingDied(name: ComponentName) {
        error = "binding died"
        val context = boundContext
        disconnect()
        if (!stopped && context != null) connect(context)
        client?.get()?.publish()
    }

    override fun onNullBinding(name: ComponentName) {
        error = "the Google app returned a null binding"
        client?.get()?.publish()
    }

    private fun cleanUp() {
        if (stopped && overlay == null) unbind()
    }

    private fun unbind() {
        val context = boundContext ?: return
        boundContext = null
        bound = false
        try {
            context.unbindService(this)
        } catch (e: IllegalArgumentException) {
            // The system had already dropped it.
        }
    }

    private fun setOverlay(value: ILauncherOverlay?) {
        overlay = value
        client?.get()?.setOverlay(value)
    }
}

/**
 * The Google app reads who is asking from the data: the package, its uid, and the versions of
 * the protocol the client speaks.
 */
private fun overlayIntent(context: Context): Intent =
    Intent(OVERLAY_ACTION)
        .setPackage(GOOGLE_APP)
        .setData(
            Uri.parse("app://${context.packageName}:${Process.myUid()}")
                .buildUpon()
                .appendQueryParameter("v", CLIENT_VERSION.toString())
                .appendQueryParameter("cv", CLIENT_SERVICE_VERSION.toString())
                .build(),
        )

private inline fun bindOverlay(
    context: Context,
    connection: ServiceConnection,
    flags: Int,
    onError: (String) -> Unit,
): Boolean {
    val bound = try {
        context.bindService(overlayIntent(context), connection, flags)
    } catch (e: SecurityException) {
        onError("bindService: $e")
        Log.w(TAG, "Not allowed to bind the overlay service", e)
        false
    }
    if (!bound) {
        onError("bindService returned false")
        // A refused binding still has to be released.
        try {
            context.unbindService(connection)
        } catch (e: IllegalArgumentException) {
        }
    }
    return bound
}
