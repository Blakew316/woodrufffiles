package com.woodruff.tvexplorer.screensaver

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.Drawable
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.service.dreams.DreamService
import android.view.Gravity
import android.view.KeyEvent
import android.view.WindowManager
import android.view.animation.AccelerateDecelerateInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import coil.request.CachePolicy
import coil.request.Disposable
import coil.request.ImageRequest
import com.woodruff.tvexplorer.nest.Doorbell
import com.woodruff.tvexplorer.player.DoorbellActivity
import com.woodruff.tvexplorer.player.ViewGlide
import com.woodruff.tvexplorer.ui.motion.TvMotion
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

/**
 * Full-screen photo slideshow with a clock, shared by the system screensaver ([SlideshowDream])
 * and the in-app one ([SlideshowActivity]). Photos keep their own aspect ratio (no cropping) and
 * cross-fade. Plain Views rather than Compose, because a DreamService isn't a lifecycle owner.
 */
@SuppressLint("ViewConstructor")
class SlideshowView(context: Context) : FrameLayout(context) {
    // The app's image loader and one shared thread: a new loader (with its own memory cache) and
    // a new thread on every slideshow start added up on a TV that's left on for days.
    private val loader = coil.Coil.imageLoader(context)
    private val main = Handler(Looper.getMainLooper())
    private val io = sharedIo
    private var front = image()
    private var back = image()
    private val clock = TextView(context).apply {
        setTextColor(Color.WHITE)
        textSize = 34f
        setShadowLayer(12f, 0f, 2f, Color.BLACK)
        setPadding(64, 0, 0, 48)
    }
    private val message = TextView(context).apply {
        setTextColor(Color.WHITE)
        textSize = 22f
        gravity = Gravity.CENTER
        setPadding(96, 0, 96, 0)
    }
    // The fades play at their own speed, whatever Android's animation scales are: on a TV with those
    // off, Android's animators jumped from one photo to the next. Each photo's on the curve its
    // cross-fade always had (Android's default for animations).
    private val fades = HashMap<ImageView, ViewGlide>()
    private fun fade(photo: ImageView) = fades.getOrPut(photo) { ViewGlide(photo, AccelerateDecelerateInterpolator()) }
    private val messageFade = ViewGlide(message)
    private var photos: List<File> = emptyList()
    private var index = 0
    private var request: Disposable? = null
    /** The next photo, decoded while the current one shows, so it fades in right on its turn. */
    private var ready: Pair<File, Drawable>? = null
    /** Its turn came before it was decoded: it shows the moment it is. */
    private var waiting = false
    /** The photo on screen. */
    private var shown: File? = null
    /** Photos in a row that couldn't be read. */
    private var misses = 0
    private var running = false
    /** Which [start] this is: a folder scan finishing after a later start (or a stop) shows nothing. */
    private var run = 0

    init {
        setBackgroundColor(Color.BLACK)
        addView(back, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        addView(front, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        addView(message, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        addView(clock, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.BOTTOM or Gravity.START))
        back.alpha = 0f
    }

    private fun image() = ImageView(context).apply { scaleType = ImageView.ScaleType.FIT_CENTER }

    private val tick = object : Runnable {
        override fun run() {
            clock.text = SimpleDateFormat("h:mm  ·  EEEE, MMMM d", Locale.getDefault()).format(Date())
            main.postDelayed(this, 15_000)
        }
    }

    private val advance = object : Runnable {
        override fun run() {
            showNext()
            main.postDelayed(this, Appearance.seconds * 1000L)
        }
    }

    // Decodes the next photo unless one is ready or on its way. After a fade it waits for the fade
    // to finish, so the two don't compete for the TV's CPU.
    private val preloadNext = Runnable { if (ready == null && request == null) preload() }

    /** Show only today's "On this day" photos. */
    var memoriesOnly = false

    fun start() {
        if (running) return
        running = true
        val mine = ++run
        misses = 0
        Appearance.load(context)
        main.post(tick)
        // (Its words fading from the last time it ran stop where they are.)
        messageFade.stop()
        message.alpha = 1f
        // Back to it (from the doorbell's camera, say): the photo it showed stays, with no "Loading".
        message.text = if (shown != null) "" else "Loading photos…"
        // Walking a large photo folder can take a moment; don't block the UI thread.
        io.execute {
            val all = Appearance.photos(context)
            // "On this day" photos first (or only them, when opened from Home's Memories).
            val memories = runCatching { com.woodruff.tvexplorer.photos.Memories.forToday(context) { all } }.getOrDefault(emptyList())
            val found = if (memoriesOnly) memories else memories + (all - memories.toSet())
            main.post {
                // Stopped meanwhile, or stopped and started again (the doorbell's camera opening and closing over
                // "Loading photos…"): only the newest scan moves the slideshow on, or each photo got half its turn.
                if (!running || mine != run) return@post
                photos = found
                if (found.isEmpty()) {
                    message.text = "No photos yet.\n\nSend photos from your phone (Woodruff → Files), then pick their folder in Settings → Screensaver."
                } else {
                    // "Loading photos…" fades away as the first photo fades in (it used to vanish at once).
                    messageFade.fadeTo(0f, TvMotion.DismissMs)
                    messageFade.then { message.text = "" }
                    main.post(advance)
                }
            }
        }
    }

    fun stop() {
        running = false
        main.removeCallbacksAndMessages(null)
        request?.dispose()
        request = null
        ready = null
        waiting = false
    }

    private fun showNext() {
        if (photos.isEmpty() || single()) return
        val next = ready
        if (next == null) {
            waiting = true
            if (request == null) preload()
            return
        }
        ready = null
        fadeIn(next.first, next.second)
    }

    /** Only one photo, and it's up: it just stays (nothing to change to, nothing to decode again). */
    private fun single() = photos.size == 1 && shown == photos[0]

    private fun preload() {
        if (!running || photos.isEmpty() || single()) return
        val file = photos[index % photos.size]
        index++
        request?.dispose()
        request = loader.enqueue(
            ImageRequest.Builder(context)
                .data(file)
                .size(1920, 1080)
                // Kept out of the app's image cache: each photo shows once a round, and there it only
                // pushed out the Movies and TV Shows posters, which then had to be decoded again.
                // The next photo waits in [ready] instead.
                .memoryCachePolicy(CachePolicy.DISABLED)
                .target(
                    onSuccess = { d: Drawable -> loaded(file, d) },
                    onError = { _ -> failed() },
                )
                .build(),
        )
    }

    private fun loaded(file: File, d: Drawable) {
        request = null
        misses = 0
        if (!running) return
        if (waiting) {
            waiting = false
            fadeIn(file, d)
        } else {
            ready = file to d
        }
    }

    private fun failed() {
        request = null
        // Skip a photo that can't be read; after a whole round of them, wait for the next turn.
        if (running && ++misses < photos.size) main.post(preloadNext)
    }

    private fun fadeIn(file: File, d: Drawable) {
        shown = file
        back.setImageDrawable(d)
        fade(back).run { fadeTo(1f, FADE_MS); then(null) }
        val old = front
        // Once hidden, the old photo lets go of its picture: only the one on screen and the next are held.
        fade(old).run { fadeTo(0f, FADE_MS); then { if (old.alpha == 0f) old.setImageDrawable(null) } }
        front = back
        back = old
        front.bringToFront()
        message.bringToFront()
        clock.bringToFront()
        main.removeCallbacks(preloadNext)
        main.postDelayed(preloadNext, FADE_MS.toLong())
    }
}

private const val FADE_MS = 1200

/**
 * The TV's own screensaver ("Daydream"), when chosen in the TV's settings or with adb. With
 * "Pop-ups over other apps" allowed, a doorbell ring wakes it and opens the camera; Back (or 2
 * minutes without a key) then returns to whatever the TV showed under it.
 */
class SlideshowDream : DreamService() {
    private var view: SlideshowView? = null
    private var doorbell: Doorbell.Watch? = null

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        isInteractive = false
        isFullscreen = true
        view = SlideshowView(this).also { setContentView(it) }
    }

    override fun onDreamingStarted() {
        super.onDreamingStarted()
        up = this
        // The phone connection (camera alerts, update checks), if Android closed it and refused its restart.
        runCatching { com.woodruff.tvexplorer.server.TransferService.startAgain(applicationContext) }
        view?.start()
        doorbell = Doorbell.watchFor(Doorbell.Host.SCREENSAVER) { ring -> openDoorbell(ring) }
    }

    override fun onDreamingStopped() {
        if (up === this) up = null
        // A notice's card drawn in the screensaver's own window goes with it.
        com.woodruff.tvexplorer.notify.NoticeOverlay.ownerStopped(this)
        doorbell?.stop()
        doorbell = null
        view?.stop()
        super.onDreamingStopped()
    }

    companion object {
        /** The screensaver while it's up: on a TV that doesn't let Woodruff draw over other apps, a notice's card goes in its window. */
        @Volatile var up: SlideshowDream? = null
            private set
    }

    private fun openDoorbell(ring: Doorbell.Ring) {
        // A task of its own: closing it shows what was under the screensaver (the launcher, an app),
        // not Woodruff's last screen. Started while the screensaver is still up, then it wakes. Kept
        // out of the TV's recent apps: once closed (or left), there's nothing there to go back to.
        runCatching {
            startActivity(
                DoorbellActivity.intent(this, ring, DoorbellActivity.Origin.SCREENSAVER)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_MULTIPLE_TASK or Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS),
            )
        }.onFailure {
            android.util.Log.w("Slideshow", "couldn't open the doorbell from the screensaver", it)
            // No view on its way after all: the next ring isn't kept for one, and this one's card shows.
            Doorbell.unclaim(ring)
        }
        runCatching { if (Build.VERSION.SDK_INT >= 29) wakeUp() else finish() }
    }
}

/** In-app slideshow: started from Settings or after the idle timeout. Any button closes it. */
class SlideshowActivity : Activity(), com.woodruff.tvexplorer.update.Restore.Restorable {
    private lateinit var view: SlideshowView
    /** Started by the player's sleep timer: it never keeps the screen on, so the TV sleeps by its own timers. */
    private var asleep = false
    private val screen = Handler(Looper.getMainLooper())
    private val lookAgain = Runnable { keepScreenOn() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        asleep = intent.getBooleanExtra(EXTRA_ASLEEP, false)
        view = SlideshowView(this).apply { memoriesOnly = intent.getBooleanExtra(EXTRA_MEMORIES, false) }
        setContentView(view)
        current = java.lang.ref.WeakReference(this)
    }

    /**
     * The screen stays on while someone may be watching: until [SLIDESHOW_SCREEN_ON_MS] after Woodruff was last used
     * (a key, or the slideshow coming on screen: [com.woodruff.tvexplorer.util.Presence]). Then the TV's own
     * screensaver and sleep timers run again, as over any other screen of Woodruff's. After the player's sleep timer
     * it doesn't keep the screen on at all.
     */
    private fun keepScreenOn() {
        screen.removeCallbacks(lookAgain)
        val left = slideshowScreenOnFor(com.woodruff.tvexplorer.util.Presence.sinceUseMs(), asleep)
        if (left > 0) {
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            screen.postDelayed(lookAgain, left)
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    override fun onDestroy() {
        if (current?.get() === this) current = null
        super.onDestroy()
    }

    /** A doorbell ring opens the camera over the slideshow; Back (or 2 minutes without a key) returns here. */
    private var doorbell: Doorbell.Watch? = null

    override fun onStart() {
        super.onStart()
        keepScreenOn()
        view.start()
        com.woodruff.tvexplorer.remote.TvScreen.attach(this)
        doorbell = Doorbell.watchFor(Doorbell.Host.SLIDESHOW) { ring -> startActivity(doorbellIntent(this, ring)) }
    }

    /**
     * Left on purpose (the remote's Home, another app, a video started from the phone): the slideshow
     * ends, so opening Woodruff again from the TV's apps shows Woodruff where it was, not its
     * screensaver. (Woodruff's main screen opens to where it was, so the slideshow over it would come
     * back too.) The doorbell's camera opening over it doesn't count ([doorbellIntent]).
     */
    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        finish()
    }

    override fun onStop() {
        screen.removeCallbacks(lookAgain)
        doorbell?.stop()
        doorbell = null
        com.woodruff.tvexplorer.remote.TvScreen.detach(this)
        view.stop()
        super.onStop()
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean { finish(); return true }

    /**
     * After an update, the slideshow runs again (update/Restore). Not the one after the player's sleep timer: put back,
     * it would keep the screen on; the screen under it comes back instead, and the TV sleeps by its own timers.
     */
    override fun restoreRoute(): com.woodruff.tvexplorer.update.Restore.Route? =
        if (asleep) null else com.woodruff.tvexplorer.update.Restore.Slideshow(memories = view.memoriesOnly)

    companion object {
        private const val EXTRA_MEMORIES = "memories"
        private const val EXTRA_ASLEEP = "asleep"

        /** The slideshow up now, if one is. Main thread. */
        private var current: java.lang.ref.WeakReference<SlideshowActivity>? = null

        /**
         * The doorbell's camera over the slideshow: opened by the ring, not by someone leaving, so the
         * slideshow stays under it ([onUserLeaveHint]) and Back returns to it.
         */
        internal fun doorbellIntent(c: Context, ring: Doorbell.Ring): Intent =
            DoorbellActivity.intent(c, ring, DoorbellActivity.Origin.SLIDESHOW).addFlags(Intent.FLAG_ACTIVITY_NO_USER_ACTION)

        /**
         * Someone left Woodruff from the doorbell's camera over the slideshow (the remote's Home, another
         * app): the slideshow ends as well, as it would have if it had been left itself. Main thread.
         */
        fun leftFromAbove() {
            current?.get()?.takeIf { !it.isFinishing }?.finish()
        }

        fun start(context: Context, memories: Boolean = false, asleep: Boolean = false) = context.startActivity(intent(context, memories, asleep))

        /** [memories]: only today's "On this day" photos. [asleep]: after the player's sleep timer (the screen isn't kept on). */
        fun intent(context: Context, memories: Boolean = false, asleep: Boolean = false): Intent =
            Intent(context, SlideshowActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                .putExtra(EXTRA_MEMORIES, memories).putExtra(EXTRA_ASLEEP, asleep)
    }
}

/**
 * How much longer Woodruff's own slideshow keeps the screen on, [sinceUseMs] after Woodruff was last used: what's left of
 * [SLIDESHOW_SCREEN_ON_MS], and nothing after the player's sleep timer ([asleep]). Nothing left: the TV's own timers run.
 */
internal fun slideshowScreenOnFor(sinceUseMs: Long, asleep: Boolean): Long =
    if (asleep) 0 else (SLIDESHOW_SCREEN_ON_MS - sinceUseMs).coerceAtLeast(0)

/**
 * An hour: a slideshow someone puts on (or that starts when Woodruff sits idle) shows that long without a key pressed
 * before the TV's screensaver and sleep timers may take over, so the screen doesn't go dark under someone watching, and
 * a TV left on with nobody there still goes to sleep by itself.
 */
internal const val SLIDESHOW_SCREEN_ON_MS = 60 * 60_000L

/** Folder scans for every slideshow run on this one background thread. */
private val sharedIo = Executors.newSingleThreadExecutor()
