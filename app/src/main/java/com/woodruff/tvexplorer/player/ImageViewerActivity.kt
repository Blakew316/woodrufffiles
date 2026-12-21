package com.woodruff.tvexplorer.player

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Text
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.woodruff.tvexplorer.cloud.GoogleAuth
import com.woodruff.tvexplorer.ui.motion.TvMotion
import com.woodruff.tvexplorer.ui.motion.useAppMotion
import androidx.compose.runtime.produceState
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File

/**
 * Full-screen photo viewer for local and Google Drive photos. Left/Right: previous/next. Up: rotate. OK: start/stop slideshow.
 * One photo cross-fades into the next. Opened again while it's up (a phone showing another photo from Family
 * Memories), it changes the photo it shows instead of another viewer opening over it.
 */
class ImageViewerActivity : ComponentActivity(), com.woodruff.tvexplorer.update.Restore.Restorable {
    override fun onStart() { super.onStart(); com.woodruff.tvexplorer.remote.TvScreen.attach(this) }
    override fun onStop() { com.woodruff.tvexplorer.remote.TvScreen.detach(this); super.onStop() }

    /** The photos (MediaRef keys), their titles, the one shown and how far it's turned: set by each intent. */
    private var paths by mutableStateOf<List<String>>(emptyList())
    private var titles by mutableStateOf<List<String>>(emptyList())
    private var index by mutableIntStateOf(0)
    private var rotation by mutableFloatStateOf(0f)
    /** Its slideshow: 0 = off, otherwise a run token (OK starts and stops it). */
    private var slideshow by mutableIntStateOf(0)

    /** The photo on screen among the rest, and whether its slideshow runs: an update puts it back (update/Restore). */
    override fun restoreRoute(): com.woodruff.tvexplorer.update.Restore.Route? =
        com.woodruff.tvexplorer.update.Restore.photo(paths, titles, index, slideshow != 0)

    /** Takes what [intent] asks to show; false when it names no photo. */
    private fun take(intent: Intent): Boolean {
        val start = intent.getStringExtra(EXTRA_START)
        val given = intent.getStringArrayListExtra(EXTRA_PATHS)
        val list = photosFor(paths, given, start) ?: return false
        if (list !== paths) {
            paths = list
            titles = if (given.isNullOrEmpty()) emptyList() else intent.getStringArrayListExtra(EXTRA_TITLES).orEmpty()
        }
        index = list.indexOf(start).coerceAtLeast(0)
        rotation = 0f
        return true
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        // A follow (only where to go) keeps the photos this was opened with, so a viewer Android re-creates still has them.
        setIntent(if (intent.hasExtra(EXTRA_PATHS)) intent else Intent(getIntent()).putExtra(EXTRA_START, intent.getStringExtra(EXTRA_START)))
        take(intent)
    }

    // While it's in front, the phone's Show on TV may move it with just the next photo ([follow]; finding 47).
    override fun onResume() { super.onResume(); showing(paths) }
    override fun onPause() { showing(null, paths); super.onPause() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!take(intent)) { finish(); return }
        // Put back after an update with its slideshow running: it carries on.
        if (intent.getBooleanExtra(com.woodruff.tvexplorer.update.Restore.EXTRA_SLIDESHOW, false)) slideshow = (1..Int.MAX_VALUE).random()
        // The app's motion plays at its own speed, even on a TV with Android's animations turned off.
        window.decorView.useAppMotion(lifecycle)

        setContent {
            val focus = remember { FocusRequester() }
            val context = LocalContext.current
            val needsDrive = remember(paths) { paths.any { MediaRef.parse(it).needsDriveAuth } }
            val path = paths[index.coerceIn(0, paths.size - 1)]
            // Asked again at each photo: a sign-in ends within the hour, and a viewer left open (a slideshow)
            // went on sending the one it opened with, every photo after that coming up black. One still good
            // comes straight back; with none to be had just now, the last one stays. One ask at a time: with
            // Google out of reach each waits a good while for its answer, and a slideshow would start another
            // behind it every five seconds, each holding a thread the rest of the app loads with.
            val asking = remember { Mutex() }
            val driveToken by produceState<String?>(null, needsDrive, path) {
                if (needsDrive) asking.withLock { GoogleAuth.token(context) }?.let { value = it }
            }
            val title = titles.getOrNull(index) ?: File(path).name
            fun go(delta: Int) { index = (index + delta + paths.size) % paths.size; rotation = 0f }

            // Each photo has its five seconds from when it came up: one chosen with Left / Right or from the
            // phone was replaced a moment later, on the beat of the one before it.
            LaunchedEffect(slideshow, path) {
                while (slideshow != 0) { delay(5000); go(1) }
            }
            // The photos either side, decoded ahead (local ones), so the next one is ready to fade in.
            LaunchedEffect(path) {
                val size = context.resources.displayMetrics
                val loader = coil.Coil.imageLoader(context)
                for (d in listOf(1, -1)) {
                    val ref = MediaRef.parse(paths[(index + d + paths.size) % paths.size])
                    if (ref is MediaRef.Local) {
                        loader.enqueue(ImageRequest.Builder(context).data(File(ref.path)).size(size.widthPixels, size.heightPixels).build())
                    }
                }
            }

            Box(
                Modifier
                    .fillMaxSize()
                    .background(Color.Black)
                    .focusRequester(focus)
                    .focusable()
                    .onKeyEvent { e ->
                        if (e.type != KeyEventType.KeyDown) return@onKeyEvent false
                        when (e.key) {
                            Key.DirectionRight, Key.MediaNext -> { go(1); true }
                            Key.DirectionLeft, Key.MediaPrevious -> { go(-1); true }
                            Key.DirectionUp -> { rotation = (rotation + 90f) % 360f; true }
                            Key.DirectionDown -> { rotation = (rotation + 270f) % 360f; true }
                            Key.DirectionCenter, Key.Enter, Key.MediaPlayPause -> {
                                // Held down, OK repeats: only its first press starts or stops it (it flipped on and off).
                                if (e.nativeKeyEvent.repeatCount == 0) {
                                    slideshow = if (slideshow == 0) (1..Int.MAX_VALUE).random() else 0
                                }
                                true
                            }
                            else -> false
                        }
                    },
                contentAlignment = Alignment.Center,
            ) {
                Crossfade(
                    targetState = Shown(path, rotation),
                    animationSpec = tween(CrossfadeMs, easing = TvMotion.GlideEase),
                    label = "photo",
                ) { shown ->
                    val ref = MediaRef.parse(shown.path)
                    AsyncImage(
                        model = ImageRequest.Builder(context)
                            .data(
                                when {
                                    ref is MediaRef.Local -> File(ref.path)
                                    ref.needsDriveAuth && driveToken == null -> null // wait for the token rather than fire a request that 401s
                                    else -> ref.uri.toString()
                                },
                            )
                            .apply { if (ref.needsDriveAuth && driveToken != null) addHeader("Authorization", "Bearer $driveToken") }
                            .build(),
                        contentDescription = title,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxSize().rotate(shown.rotation),
                    )
                }
                Text(
                    "$title   ${index + 1} / ${paths.size}" + if (slideshow != 0) "   ▶ Slideshow" else "",
                    color = Color.White.copy(alpha = 0.8f),
                    modifier = Modifier.align(Alignment.BottomStart).background(Color.Black.copy(alpha = 0.5f)).padding(16.dp),
                )
            }
            LaunchedEffect(Unit) { focus.requestFocus() }
        }
    }

    /** What's on screen: a photo, turned so far. */
    private data class Shown(val path: String, val rotation: Float)

    companion object {
        /** One photo fading into the next. */
        private const val CrossfadeMs = 450
        private const val EXTRA_PATHS = "paths"
        private const val EXTRA_START = "start"
        private const val EXTRA_TITLES = "titles"

        /** [paths] are [MediaRef] keys (local paths or "drive:<id>"); [titles] line up with them. */
        fun intent(context: Context, paths: List<String>, start: String, titles: List<String> = emptyList()): Intent =
            Intent(context, ImageViewerActivity::class.java)
                .putStringArrayListExtra(EXTRA_PATHS, ArrayList(paths.ifEmpty { listOf(start) }))
                .putStringArrayListExtra(EXTRA_TITLES, ArrayList(titles))
                .putExtra(EXTRA_START, start)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

        /** The photos of the viewer in front; null while none is. */
        @Volatile private var inFront: List<String>? = null

        /** The viewer in front shows [list] (null: it left the front, if it showed [was]). Visible for tests. */
        internal fun showing(list: List<String>?, was: List<String>? = null) {
            if (list != null || was == null || inFront === was) inFront = list
        }

        /** Whether the viewer in front has [path] among its photos, so it can be moved there with [follow]. */
        fun shows(path: String): Boolean = inFront?.contains(path) == true

        /** Moves the viewer in front to [start], one of its photos ([shows]): a tiny intent rather than the whole list again. */
        fun follow(context: Context, start: String): Intent =
            Intent(context, ImageViewerActivity::class.java).putExtra(EXTRA_START, start)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)

        /**
         * The photos to show after an intent: [given] when it brings some; else, with only where to go ([start], from
         * [follow]), the ones it has ([current]) when [start] is among them, or [start] alone when it isn't (they were
         * replaced meanwhile); null when it names no photo. The same list object when nothing changes. Visible for tests.
         */
        internal fun photosFor(current: List<String>, given: List<String>?, start: String?): List<String>? = when {
            !given.isNullOrEmpty() -> given
            start == null -> null
            start in current -> current
            else -> listOf(start)
        }
    }
}
