package com.woodruff.tvexplorer.player

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.woodruff.tvexplorer.nest.AlertPictures
import com.woodruff.tvexplorer.nest.CameraStream
import com.woodruff.tvexplorer.nest.Doorbell
import com.woodruff.tvexplorer.nest.stillOfTheVisit
import com.woodruff.tvexplorer.nest.Nest
import com.woodruff.tvexplorer.nest.NestStep
import com.woodruff.tvexplorer.ui.components.rememberOfflineShown
import com.woodruff.tvexplorer.ui.motion.AppMotion
import com.woodruff.tvexplorer.ui.motion.DpadGate
import com.woodruff.tvexplorer.ui.motion.TvMotion
import com.woodruff.tvexplorer.ui.motion.useAppMotion
import com.woodruff.tvexplorer.ui.screens.CameraCaption
import com.woodruff.tvexplorer.ui.screens.CameraPicture
import com.woodruff.tvexplorer.ui.screens.CameraScrim
import com.woodruff.tvexplorer.ui.screens.CameraWords
import com.woodruff.tvexplorer.ui.screens.LiveVideo
import com.woodruff.tvexplorer.ui.screens.cameraHint
import com.woodruff.tvexplorer.ui.screens.rangAt
import com.woodruff.tvexplorer.ui.theme.ThemeSetting
import com.woodruff.tvexplorer.ui.theme.TvExplorerTheme
import com.woodruff.tvexplorer.util.NetworkWatch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.withContext
import kotlinx.coroutines.delay
import java.text.DateFormat

/**
 * The doorbell's camera, live with its sound, over whatever showed when the doorbell rang
 * ([Origin]): the film (OK on the player's "Someone's at the door" card: the player keeps its place
 * underneath), Woodruff's slideshow, Woodruff as the TV's screensaver, or one of Woodruff's screens
 * (which stays exactly as it was underneath). Back returns there; Left / Right go through the other
 * cameras. A ring while it's up shows that camera, with the time it rang. While its camera connects,
 * the alert's picture from the family's Mac stands in the corner, said to be that and when, and when
 * Google is limiting camera requests it says so. It closes by itself 2 minutes after the last key press
 * or its picture first coming (over a film, 10 minutes, back to the film paused where it was),
 * and when it's left (Home, standby; not over a film, which waits for Back), so a camera nobody is
 * watching doesn't stream on with the doorbell's sound. While it's up, no update
 * restarts Woodruff under it ([com.woodruff.tvexplorer.update.OnScreen.Live]); one waiting goes in
 * once it has closed, and puts back what was under it.
 */
class DoorbellActivity : ComponentActivity(), com.woodruff.tvexplorer.update.OnScreen.Live {
    /** What the camera opened over: what Back returns to, and whether it closes by itself. */
    enum class Origin { FILM, SLIDESHOW, SCREENSAVER, SCREEN }

    private val main = Handler(Looper.getMainLooper())
    private val autoClose = Runnable { close() }
    /** Left for something else and not back: it goes (see onStop). */
    private val leave = Runnable { if (!isFinishing) finish() }
    private var origin = Origin.FILM
    /** Whether [CameraStreams] has been told this view is up. */
    private var ringViewSaid = false
    private var watch: Doorbell.Watch? = null
    /** The latest ring while it's up: the view switches to that camera. */
    private var asked by mutableStateOf<Doorbell.Ring?>(null)
    /** Going: with the TV's window animations off, the black cover fades in first. */
    private var leaving by mutableStateOf(false)
    /** The TV's window animations are off: the picture fades from and to black itself. */
    private var fades = false
    /** Reading whether the cameras are connected (off the main thread); until it's done that isn't news. */
    private var checking: Job? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ThemeSetting.load(this)
        checking = Nest.warm() // lists the cameras if this TV hasn't yet (off the main thread)
        origin = runCatching { Origin.valueOf(intent.getStringExtra(EXTRA_ORIGIN).orEmpty()) }.getOrDefault(Origin.FILM)
        val camera = intent.getStringExtra(EXTRA_CAMERA)
        // When the ring that opened it rang (from the player's card: the doorbell remembers).
        val since = intent.getLongExtra(EXTRA_AT, 0L).takeIf { it > 0 }
            ?: camera?.let { Doorbell.ringTimes.value[it] } ?: Long.MAX_VALUE
        val back = backPhrase(origin, intent.getStringExtra(EXTRA_BACK_TO))
        // The app's motion plays at its own speed, even on a TV with Android's animations turned off; and
        // whether Android will glide this screen in and out at all (its window animation scale).
        window.decorView.useAppMotion(lifecycle)
        AppMotion.refresh(this)
        fades = !(AppMotion.windowsAnimate || AppMotion.reduced)
        val clock = android.text.format.DateFormat.getTimeFormat(this)
        setContent { TvExplorerTheme { Camera(camera, since, back, clock) } }
    }

    override fun onStart() {
        super.onStart()
        // Up: the screen under it keeps its cameras' streams (it stops after this starts), and a first refusal by
        // Google waits 15 s.
        if (!ringViewSaid) { ringViewSaid = true; com.woodruff.tvexplorer.nest.CameraStreams.ringView(true, origin == Origin.SCREEN) }
        main.removeCallbacks(leave)
        com.woodruff.tvexplorer.remote.TvScreen.attach(this)
        // Another ring while it's up: that camera, here (it's the notice; nothing pops up over it).
        // Going away already, it lets the ring go: its card pops up a moment later instead.
        watch = Doorbell.watchFor(Doorbell.Host.VIEW) { ring ->
            if (isFinishing || leaving) Doorbell.unclaim(ring)
            else { asked = ring; armAutoClose() }
        }
        armAutoClose()
    }

    /**
     * Opened again while it's up or still opening (it's single-top): another doorbell rang just then,
     * on a screen that hadn't seen this one yet. Its camera shows here, so there's one view and one Back.
     */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        val camera = intent.getStringExtra(EXTRA_CAMERA) ?: return
        val at = intent.getLongExtra(EXTRA_AT, 0L).takeIf { it > 0 } ?: Doorbell.ringTimes.value[camera] ?: System.currentTimeMillis()
        if (!isFinishing && !leaving) asked = Doorbell.Ring(0, camera, at, Doorbell.Host.VIEW)
        armAutoClose()
    }

    /** Left on purpose (the remote's Home, another app): over Woodruff's slideshow, that ends too, so Woodruff opens to itself next time. */
    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (origin == Origin.SLIDESHOW) com.woodruff.tvexplorer.screensaver.SlideshowActivity.leftFromAbove()
    }

    override fun onStop() {
        // Before the rest: what is still held under it and wasn't taken back (Woodruff left the screen) closes now.
        if (ringViewSaid) { ringViewSaid = false; com.woodruff.tvexplorer.nest.CameraStreams.ringView(false, origin == Origin.SCREEN) }
        watch?.stop()
        watch = null
        main.removeCallbacks(autoClose)
        com.woodruff.tvexplorer.remote.TvScreen.detach(this)
        super.onStop()
        // Left for something else (Home, standby, another app): over a film it waits (Back returns to
        // the film as it was); anywhere else the visitor is long gone by the time anyone comes back.
        // Not at once: opened from the TV's screensaver, Android may start it behind the screensaver
        // and stop it again until the screensaver has gone.
        if (origin != Origin.FILM && !isChangingConfigurations) main.postDelayed(leave, LEAVE_GRACE_MS)
    }

    override fun onDestroy() {
        main.removeCallbacks(leave)
        main.removeCallbacks(autoClose)
        super.onDestroy()
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        // Any key while it's up: someone's watching, the 2 minutes start again.
        if (event.action == KeyEvent.ACTION_DOWN) armAutoClose()
        // Left / Right held: the next camera only once the last one's move has been drawn, as on
        // Woodruff's other screens, instead of a camera (and a stream to start) per repeat.
        if (DpadGate.shouldDrop(event)) return true
        return super.dispatchKeyEvent(event)
    }

    private fun armAutoClose() {
        liveSeen = false
        main.removeCallbacks(autoClose)
        main.postDelayed(autoClose, autoCloseMs(origin))
    }

    /** Whether the picture has come live since the time to close was last counted from ([armAutoClose]). */
    private var liveSeen = false

    /**
     * The picture came live: the time to close counts from now, once (not at each stall and recovery after). The
     * wait for it (Google limiting camera requests, a doorbell waking) used the 2 minutes up, and the view closed
     * as its picture came.
     */
    private fun cameLive() {
        if (liveSeen || isFinishing || leaving || watch == null) return
        main.removeCallbacks(autoClose)
        main.postDelayed(autoClose, autoCloseMs(origin))
        liveSeen = true
    }

    /** Away as Back does it: the pop-up's window animation, or the cover fading to black first. */
    private fun close() {
        if (isFinishing) return
        if (fades) leaving = true else finish()
    }

    @Composable
    private fun Camera(camera: String?, since: Long, back: String, clock: DateFormat) {
        val state by Nest.state.collectAsStateWithLifecycle()
        val times by Doorbell.ringTimes.collectAsStateWithLifecycle()
        val networkUp by NetworkWatch.online.collectAsStateWithLifecycle()
        val cams = state.cameras
        // The camera that rang first, then Left / Right go through the rest. A ring while it's up
        // asks for its camera (another doorbell, or this one again). One the list doesn't have yet
        // (just added) shows as soon as the list has it, unless Left / Right chose another meanwhile.
        var wanted by remember { mutableStateOf(camera) }
        val ring = asked
        LaunchedEffect(ring) { if (ring != null) wanted = ring.camera }
        var index by remember { mutableIntStateOf(-1) }
        LaunchedEffect(cams, wanted) {
            val i = cams.indexOfFirst { it.name == wanted }
            if (i >= 0) index = i else if (index !in cams.indices) index = if (cams.isEmpty()) -1 else 0
        }
        val cam = cams.getOrNull(index)
        // The camera whose picture shows: the one chosen, once Left / Right have stopped for a moment
        // ([CAMERA_SETTLE_MS]); its name changes at once. Each camera passed used to start a stream of
        // its own from Google, one every 2 s, so the one stopped on waited for those, and a few flicks
        // could reach Google's limit on camera streams ("Reconnecting…" for a minute or more). Opening,
        // or another doorbell ringing, shows its camera at once.
        var flicked by remember { mutableStateOf(false) }
        val live = settledWhileFlicked(cam, flicked, onSettled = { flicked = false })
        // Offline words only after the grace every offline state waits (a TV just woken is usually
        // back on its Wi-Fi by then), and gone the moment it's back.
        val offline = rememberOfflineShown(!networkUp)
        // Whether the cameras are connected has been read since this opened (a moment, off the main
        // thread): before that, a view Woodruff just started again isn't told they aren't.
        var checked by remember { mutableStateOf(checking?.isCompleted != false) }
        LaunchedEffect(Unit) { checking?.join(); checked = true }
        // The alert's picture from the family's Mac for the camera on screen, if it's of this moment
        // ([stillOfTheVisit]): in the corner at its own size while the camera connects, said to be the alert's.
        // One that comes after the view opened (the usual order) is taken as it comes.
        val stillOf = live?.name
        val still by produceState<AlertPictures.Large?>(null, stillOf) {
            value = null
            val name = stillOf ?: return@produceState
            suspend fun look() {
                val found = withContext(Dispatchers.Default) { AlertPictures.large(name) }
                if (found != null && stillOfTheVisit(found.taken, found.alert.at, found.cameAgoMs)) value = found
            }
            look()
            AlertPictures.arrivals.collect { if (it.alert.camera == name) look() }
        }
        // Google said "too many requests": said plainly while it lasts (over 3 s: not the usual gap between starts).
        val limitedUntil by CameraStream.limitedUntil.collectAsStateWithLifecycle()
        val limited by produceState(false, limitedUntil) {
            while (true) {
                val left = limitedUntil - SystemClock.elapsedRealtime()
                value = left > 3_000
                if (left <= 0) break
                delay(1_000)
            }
        }
        val focus = remember { FocusRequester() }
        // Android glides this screen in like a pop-up, and back out. With the TV's window animations
        // off it would just appear (and vanish going): its picture fades in from black instead, and
        // back to black before it closes. A black cover over it fades: the live picture is a
        // SurfaceView, which no layer can fade.
        val cover = remember { if (fades) Animatable(1f) else null }
        LaunchedEffect(leaving) {
            if (cover == null) return@LaunchedEffect
            if (!leaving) cover.animateTo(0f, tween(TvMotion.PresentMs, easing = TvMotion.GlideEase))
            else { cover.animateTo(1f, tween(TvMotion.DismissMs, easing = TvMotion.GlideEase)); finish() }
        }
        BackHandler(enabled = cover != null) { leaving = true }
        Box(
            Modifier
                .fillMaxSize()
                .focusRequester(focus)
                .onKeyEvent { e ->
                    if (e.type != KeyEventType.KeyDown || cams.size < 2 || index < 0) return@onKeyEvent false
                    when (e.key) {
                        Key.DirectionRight -> { index = (index + 1) % cams.size; wanted = null; flicked = true; true }
                        Key.DirectionLeft -> { index = (index - 1 + cams.size) % cams.size; wanted = null; flicked = true; true }
                        else -> false
                    }
                }
                .focusable(),
        ) {
            DoorbellPage(
                eyebrow = cam?.let { c -> times[c.name]?.takeIf { it >= since } }?.let { rangAt(it, clock) },
                title = cam?.label ?: "Doorbell",
                hint = cameraHint(back, cams.size),
                message = when {
                    // (It only opens with the cameras connected; this is in case they were signed out meanwhile.)
                    state.step != NestStep.CONNECTED -> if (checked) "Connect your cameras in the Command Center first" else "Connecting…"
                    cam != null && !cam.webRtc -> "This camera model doesn’t support live view here"
                    offline -> "Offline · reconnecting…"
                    cam == null -> "Connecting…"
                    else -> null
                },
                still = still?.let { s -> { m -> AlertStill(s, clock, m) } },
                note = "Google is limiting camera requests. Trying again shortly.".takeIf { limited },
            ) { onPicture ->
                // One video view for the whole visit, as full screen in the Command Center has: Left /
                // Right (or another doorbell ringing) moves it to that camera's stream. A view per
                // camera set its GL up on the main thread at every switch, holding up the next press.
                live?.let { LiveVideo(it, audio = true, onPicture = { p -> onPicture(p); if (p == CameraPicture.LIVE) cameLive() }) }
                // Left / Right resting on the next camera: the last one's picture isn't left under its name meanwhile.
                if (live != null && live != cam) Box(Modifier.fillMaxSize().background(Color.Black))
            }
            // Over everything, a layer of its own that fades: nothing is drawn again for it.
            if (cover != null) Box(
                Modifier.matchParentSize()
                    .graphicsLayer { alpha = cover.value.coerceIn(0f, 1f); compositingStrategy = CompositingStrategy.ModulateAlpha }
                    .background(Color.Black),
            )
        }
        LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    }

    companion object {
        private const val EXTRA_CAMERA = "camera"
        private const val EXTRA_ORIGIN = "origin"
        private const val EXTRA_AT = "at"
        private const val EXTRA_BACK_TO = "backTo"

        /** Left / Right through the cameras: the picture follows once the presses have stopped this long. */
        internal const val CAMERA_SETTLE_MS = 400L
        /** Without a key press for this long it closes by itself; over a film, [FILM_AUTO_CLOSE_MS]. */
        internal const val AUTO_CLOSE_MS = 2 * 60_000L
        /** Over a film, it closes by itself back to the film after this long without a key press. */
        internal const val FILM_AUTO_CLOSE_MS = 10 * 60_000L
        /** Stopped for this long (not over a film): it was left, and goes. */
        internal const val LEAVE_GRACE_MS = 3_000L

        /** Over the film (OK on the player's card): [camera] is the one that rang (its resource name, as [Doorbell.rings] gives it). */
        fun intent(context: Context, camera: String): Intent =
            Intent(context, DoorbellActivity::class.java).putExtra(EXTRA_CAMERA, camera)

        /**
         * [camera] live from one of Woodruff's screens, with no ring (OK on its notice in Notifications): Back
         * returns to [backTo], it closes by itself as over any screen, and only a ring from now on is said to have rung.
         */
        fun look(context: Context, camera: String, backTo: String): Intent =
            intent(context, camera).putExtra(EXTRA_ORIGIN, Origin.SCREEN.name).putExtra(EXTRA_AT, System.currentTimeMillis())
                .putExtra(EXTRA_BACK_TO, backTo)

        /** For [ring], over [origin]; [backTo] names the Woodruff screen it opened over ("Home"), for its hint. */
        fun intent(context: Context, ring: Doorbell.Ring, origin: Origin, backTo: String? = null): Intent =
            intent(context, ring.camera).putExtra(EXTRA_ORIGIN, origin.name).putExtra(EXTRA_AT, ring.at)
                .apply { if (backTo != null) putExtra(EXTRA_BACK_TO, backTo) }
    }
}

/** What Back does, in the hint (doorbell.md §3.1). */
internal fun backPhrase(origin: DoorbellActivity.Origin, backTo: String?): String = when (origin) {
    DoorbellActivity.Origin.FILM -> "Back to keep watching"
    DoorbellActivity.Origin.SLIDESHOW -> "Back to the slideshow"
    DoorbellActivity.Origin.SCREENSAVER -> "Back to close"
    DoorbellActivity.Origin.SCREEN -> "Back to ${backTo ?: "Woodruff"}"
}

/**
 * [chosen] as what shows: at once, except while Left / Right are going through the choices ([flicked]: the
 * last change was theirs), when it follows only once they've stopped for [settleMs]; [onSettled] then. What
 * shows first (null before) comes at once. The doorbell view's camera: each one passed started a stream of
 * its own from Google.
 */
@Composable
internal fun <T> settledWhileFlicked(chosen: T, flicked: Boolean, onSettled: () -> Unit, settleMs: Long = DoorbellActivity.CAMERA_SETTLE_MS): T {
    var shown by remember { mutableStateOf(chosen) }
    LaunchedEffect(chosen) {
        if (flicked && shown != null && shown != chosen) delay(settleMs)
        shown = chosen
        onSettled()
    }
    return shown
}

/**
 * How long the camera stays without a key press before it closes by itself: 2 minutes, and over a film 10 (someone
 * may stay to watch the door a while; the film waits paused underneath). Over a film it never closed, and the
 * doorbell's camera streamed on with its sound until Back or the TV slept.
 */
internal fun autoCloseMs(origin: DoorbellActivity.Origin): Long =
    if (origin == DoorbellActivity.Origin.FILM) DoorbellActivity.FILM_AUTO_CLOSE_MS else DoorbellActivity.AUTO_CLOSE_MS

/**
 * The doorbell view's page: the [picture] (it says what it shows, through its argument: live frames,
 * the last picture held while it reconnects, or words) or [message] in its place, and over it the
 * caption, on the scrim whenever there's a picture under it. Always dark (a camera view), in both themes.
 */
@Composable
internal fun DoorbellPage(
    eyebrow: String?, title: String, hint: String, message: String?,
    still: (@Composable (Modifier) -> Unit)? = null, note: String? = null,
    picture: @Composable (onPicture: (CameraPicture) -> Unit) -> Unit,
) {
    var shown by remember { mutableStateOf(CameraPicture.NONE) }
    LaunchedEffect(message) { if (message != null) shown = CameraPicture.NONE }
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        if (message == null) picture { shown = it } else CameraWords(message)
        if (shown != CameraPicture.NONE && message == null) CameraScrim(Modifier.align(Alignment.TopStart))
        CameraCaption(eyebrow, title, hint, Modifier.align(Alignment.TopStart))
        // With no picture of the camera's own yet ([still]: the alert's, in the corner), and why it's taking long ([note]).
        if (shown == CameraPicture.NONE) still?.invoke(Modifier.align(Alignment.BottomEnd))
        if (note != null && shown != CameraPicture.LIVE) Text(
            note, color = Color.White.copy(alpha = 0.8f), style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.align(Alignment.BottomStart).padding(start = 28.dp, bottom = 28.dp),
        )
    }
}

/**
 * An alert's picture from the family's Mac in the corner of the doorbell's view while its camera connects: at
 * about its own size (it's 720 px at most: stretched over the screen it was a blur), with what it is and when it
 * was taken under it, so it's never taken for the live picture.
 */
@Composable
private fun AlertStill(still: AlertPictures.Large, clock: DateFormat, modifier: Modifier) {
    val image = remember(still) { still.bitmap.asImageBitmap() }
    val aspect = (still.bitmap.width.toFloat() / still.bitmap.height.coerceAtLeast(1)).coerceIn(1f, 16f / 9f)
    Column(modifier.padding(end = 28.dp, bottom = 28.dp), horizontalAlignment = Alignment.End) {
        Image(
            image, contentDescription = null, contentScale = ContentScale.Crop,
            modifier = Modifier.height(200.dp).aspectRatio(aspect).clip(RoundedCornerShape(12.dp)),
        )
        Text(
            "From the alert · ${clock.format(java.util.Date(still.taken))}", color = Color.White.copy(alpha = 0.8f),
            style = MaterialTheme.typography.bodySmall, maxLines = 1, modifier = Modifier.padding(top = 6.dp),
        )
    }
}
