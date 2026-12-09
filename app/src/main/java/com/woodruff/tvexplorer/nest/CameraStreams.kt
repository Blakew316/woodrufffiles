package com.woodruff.tvexplorer.nest

import android.app.Activity
import android.app.Application
import android.content.Context
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import org.webrtc.VideoSink

/**
 * The cameras' live streams, one per camera, shared by every view of it: Home's tiles, the camera
 * grid, full screen and the doorbell over a film. Moving between them hands the running stream over
 * instead of stopping it and asking Google for a new one, so the picture is there at once and Google
 * (which allows only a few camera requests a minute) sees far fewer.
 *
 * A stream no view shows stays up [LINGER_MS] in case the next screen shows it, then closes. It
 * closes at once when Woodruff leaves the screen (a film, another app, the screensaver), and when
 * "one at a time" moves on, which closes it without telling Google to stop ([closeIdle]); under the
 * doorbell's own view over one of Woodruff's screens it stays ([RING_HOLD_MS]), so the ring and Back
 * cost Google no commands at all: every tile was stopped as the view opened and started again after.
 * Main thread only. Every WebRTC call stays in [CameraStream]; this only decides when a stream starts and stops.
 */
object CameraStreams {
    /** How long a stream no view shows stays up for the next screen. */
    const val LINGER_MS = 10_000L

    /** The streams of the screen under the doorbell's own view stay this long for Back (the view closes itself after 2 minutes). */
    internal const val RING_HOLD_MS = 2 * 60_000L + LINGER_MS

    /** Doorbell views up now: all of them, and those over one of Woodruff's screens. */
    private var ringViews = 0
    private var ringViewsOverScreen = 0

    /** Whether the doorbell's own view is up (read from any thread): a first "too many requests" then waits 15 s, not the minute. */
    @Volatile var ringViewUp = false
        private set

    /** The doorbell's own view started ([on]) or stopped; [overScreen]: over one of Woodruff's screens, whose tiles' streams are kept. */
    fun ringView(on: Boolean, overScreen: Boolean) {
        val d = if (on) 1 else -1
        ringViews = (ringViews + d).coerceAtLeast(0)
        if (overScreen) ringViewsOverScreen = (ringViewsOverScreen + d).coerceAtLeast(0)
        ringViewUp = ringViews > 0
    }

    /** One view showing a camera; give it back with [release]. */
    class Hold internal constructor(internal val camera: String, val stream: CameraStream, internal val sink: VideoSink, internal var audio: Boolean) {
        internal var released = false
    }

    private val main = Handler(Looper.getMainLooper())
    private val pool = StreamPool<CameraStream>(
        close = { s -> runCatching { s.close() }.onFailure { Log.w("CameraStreams", "close", it) } },
        later = { ms, action ->
            val r = Runnable { action() }
            main.postDelayed(r, ms)
            val cancel: () -> Unit = { main.removeCallbacks(r) }
            cancel
        },
    )
    private var watching = false

    /** Shows [camera] in [sink]: joins its running stream, or starts one. [audio]: play its sound. */
    fun acquire(context: Context, camera: Camera, sink: VideoSink, audio: Boolean): Hold {
        watchScreens(context)
        val app = context.applicationContext
        val stream = pool.acquire(camera.name) { CameraStream(app, camera).also { it.start() } }
        stream.attach(sink, audio)
        return Hold(camera.name, stream, sink, audio)
    }

    /**
     * The view is done with its camera. [linger]: it's off to another screen, so the stream stays up a
     * moment in case that one shows the camera too; otherwise it closes now unless another view shows it.
     */
    fun release(hold: Hold, linger: Boolean) {
        if (hold.released) return
        hold.released = true
        // Detached first: once that returns nothing draws into the view, which is released next.
        hold.stream.detach(hold.sink)
        pool.release(hold.camera, hold.stream, releaseLingerMs(linger, ringViewsOverScreen > 0))
    }

    /** Sound on or off for this view (the stream plays it while any view wants it). */
    fun setAudio(hold: Hold, audio: Boolean) {
        if (hold.released || hold.audio == audio) return
        hold.audio = audio
        hold.stream.attach(hold.sink, audio)
    }

    /**
     * Closes every stream no view shows right now ("one at a time" moving on, Woodruff leaving the screen).
     * [stop] false ("one at a time" moving on): Google isn't told to stop them, and each session ends by itself
     * ([sendsStop]); every two minutes, that stop was half of what the mode cost.
     */
    fun closeIdle(stop: Boolean = true) {
        // Not the streams kept under the doorbell's view (the screen under it stopping is what asks).
        if (ringViewsOverScreen != 0) return
        if (stop) pool.closeIdle()
        else pool.closeIdle { s -> runCatching { s.close(stop = false) }.onFailure { Log.w("CameraStreams", "close", it) } }
    }

    /**
     * Any of Woodruff's screens stopping (a film starting, another app, the TV going to sleep) closes
     * what's lingering at once. Views on that screen let go themselves, as it stops.
     */
    private fun watchScreens(context: Context) {
        if (watching) return
        val app = context.applicationContext as? Application ?: return
        watching = true
        app.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
            override fun onActivityStopped(activity: Activity) { closeIdle() }
            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {}
            override fun onActivityStarted(activity: Activity) {}
            override fun onActivityResumed(activity: Activity) {}
            override fun onActivityPaused(activity: Activity) {}
            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) {}
            override fun onActivityDestroyed(activity: Activity) {}
        })
    }
}

/**
 * How long a stream stays after its last view let go: [CameraStreams.LINGER_MS] for a view off to another screen
 * ([linger]), none for one whose screen stopped, except under the doorbell's own view over that screen
 * ([underRingView]): then [CameraStreams.RING_HOLD_MS], as Back returns to the screen as it was.
 */
internal fun releaseLingerMs(linger: Boolean, underRingView: Boolean): Long = when {
    linger -> CameraStreams.LINGER_MS
    underRingView -> CameraStreams.RING_HOLD_MS
    else -> 0L
}

/**
 * Who uses which stream, and when one nobody uses closes: [CameraStreams]' bookkeeping, apart from
 * Android and WebRTC so it can be tested. [later] runs an action after a delay and returns how to
 * cancel it. Not thread-safe: one thread (the main thread) uses it.
 */
internal class StreamPool<S : Any>(
    private val close: (S) -> Unit,
    private val later: (ms: Long, action: () -> Unit) -> (() -> Unit),
) {
    private class Entry<T>(val stream: T) {
        var users = 0
        var cancelClose: (() -> Unit)? = null
    }

    private val entries = HashMap<String, Entry<S>>()

    /** The running stream for [key] (no longer closing), or a new one from [open]. */
    fun acquire(key: String, open: () -> S): S {
        val e = entries.getOrPut(key) { Entry(open()) }
        e.cancelClose?.invoke()
        e.cancelClose = null
        e.users++
        return e.stream
    }

    /**
     * One user of [stream] is done. After the last, it closes in [lingerMs] unless used again by then
     * (at once for 0). A stream that has already closed (or been replaced) is left alone.
     */
    fun release(key: String, stream: S, lingerMs: Long) {
        val e = entries[key]?.takeIf { it.stream === stream && it.users > 0 } ?: return
        if (--e.users > 0) return
        e.cancelClose?.invoke()
        e.cancelClose = null
        if (lingerMs <= 0) shut(key, e)
        else e.cancelClose = later(lingerMs) { if (entries[key] === e && e.users == 0) shut(key, e) }
    }

    /** Closes every stream nobody uses right now; [how]: in place of the usual close. */
    fun closeIdle(how: (S) -> Unit = close) {
        entries.filterValues { it.users == 0 }.forEach { (key, e) -> shut(key, e, how) }
    }

    /** The streams running now, by key. */
    fun running(): Set<String> = entries.keys.toSet()

    private fun shut(key: String, e: Entry<S>, how: (S) -> Unit = close) {
        e.cancelClose?.invoke()
        e.cancelClose = null
        if (entries[key] === e) entries.remove(key)
        how(e.stream)
    }
}
