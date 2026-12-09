package com.woodruff.tvexplorer.notify

import android.content.Context
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.res.ResourcesCompat
import com.woodruff.tvexplorer.R
import com.woodruff.tvexplorer.nest.Doorbell
import com.woodruff.tvexplorer.nest.Shelved
import com.woodruff.tvexplorer.nest.cardTakes
import com.woodruff.tvexplorer.player.GlidingCard
import com.woodruff.tvexplorer.ui.motion.AppMotion
import com.woodruff.tvexplorer.ui.motion.TvMotion

/**
 * A small card in the top-right corner over any app (needs "Display over other apps"). Plain
 * Views rather than Compose, because an overlay window has no Activity lifecycle to host Compose.
 * It never takes focus, so the remote keeps controlling whatever is playing.
 *
 * It glides down from the screen's top edge as it fades in, and back up when it goes, as the in-app
 * notice does. That's its window's animation ([R.style.Animation_TVExplorer_Notice]): WindowManager
 * runs it on the system's own thread, so it stays smooth while the TV is busy with whatever is
 * playing (this app is in the background then), and it keeps a removed card on screen until its exit
 * has run, as it does for toasts. With the TV's window animations off, WindowManager would just show
 * it and take it away: then the card glides in its window itself ([GlidingCard]), and the window goes
 * once the card has glided out.
 *
 * A camera alert's card shows its picture from the family's Mac beside the words ([addNoticePicture]);
 * one that comes while the card is up is added to it there ([picture]), and the card then stays long
 * enough for it to be looked at.
 *
 * A doorbell ring's card keeps its 25 s: nothing but another ring takes its place (what comes meanwhile is kept in
 * Notifications), and it goes when the ring's camera comes on screen after all, or something else covers it
 * ([hide]: the player's own doorbell card, the TV switched to the Apple TV, the screen going off).
 */
object NoticeOverlay {
    private val main = Handler(Looper.getMainLooper())
    private var current: Shown? = null
    /** Takes [current] away once its time is up. */
    private var dismiss: Runnable? = null

    /** The notice whose card is up now, for other threads to ask ([Notices.mayShow]); null while none is. */
    @Volatile internal var up: Notice? = null
        private set

    /** Whether a doorbell ring's camera is on screen ([Doorbell.viewUp]); replaced in tests. */
    internal var cameraUp: () -> Boolean = { Doorbell.viewUp }

    /**
     * A notice on screen: its window's view, its card (where a picture that comes later goes), the notice
     * as it shows, and its card's own glide when the window doesn't animate.
     */
    private class Shown(val wm: WindowManager, val root: View, val card: LinearLayout, val notice: Notice, val glide: GlidingCard?, val owner: Any? = null) {
        /** The alert its picture was taken for (null: it shows none) and how good a picture of it it is ([cardTakes]). */
        var pictureFor = notice.pictureFor.takeIf { notice.picture != null }
        var pictureRank = notice.pictureRank
        /** When it came up (steady clock), for how long it stays once its picture comes ([cardLeftMs]). */
        val shownAt = SystemClock.elapsedRealtime()
    }

    /**
     * One of Woodruff's own windows on screen (a screen's, or its screensaver's) that a card can be a panel of, which
     * needs no leave to draw over other apps: [wm] is that window's own manager, [owner] what says when it stops
     * ([ownerStopped]).
     */
    class OwnWindow(val wm: WindowManager, val owner: Any)

    /**
     * [notice]'s card: over whatever is on screen, or, on a TV that doesn't let Woodruff draw over other apps, in
     * [own] (the window of Woodruff's screen in front: its player, a photo, the slideshow, the doorbell's camera, its
     * screensaver). Person and motion alerts over Woodruff's own film, and a ring over a photo or the screensaver,
     * showed nothing on such a TV. The same card either way: its look, its time, its picture when that comes.
     * [own] is asked here, on the main thread, where a screen can't stop meanwhile: with none left (that screen went
     * as this waited its turn) the notice is an Android notification.
     */
    fun show(context: Context, notice: Notice, own: (() -> OwnWindow?)? = null) = main.post {
        // Its camera alert's picture, if that came while this waited its turn on the main thread.
        val n = Notices.withPicture(notice)
        val ring = n.chime == Chime.Sound.DOORBELL
        // A ring's camera on screen is its notice: a card for it that comes late stays off it.
        if (ring && cameraUp()) return@post
        // A ring's card stays its time: only another ring takes its place (anything else is in Notifications).
        if (!ring && current?.notice?.chime == Chime.Sound.DOORBELL) return@post
        val app = context.applicationContext
        val place = own?.invoke()
        if (own != null && place == null) { Notices.systemNotification(app, n); return@post }
        val wm = place?.wm ?: app.getSystemService(WindowManager::class.java)
        // A newer notice replaces the one up: that one glides away as this one comes in over it.
        dismiss?.let { main.removeCallbacks(it) }
        dismiss = null
        current?.let { takeAway(it) }
        current = null
        up = null
        val density = app.resources.displayMetrics.density
        fun dp(v: Int) = (v * density).toInt()
        val font = runCatching { ResourcesCompat.getFont(app, R.font.inter_semibold) }.getOrNull()
        val fontBody = runCatching { ResourcesCompat.getFont(app, R.font.inter_regular) }.getOrNull()

        // Where it's from, the title and what it says.
        val words = LinearLayout(app).apply {
            orientation = LinearLayout.VERTICAL
            addView(TextView(app).apply {
                text = when (n.source) { NoticeSource.PHONE -> "From your phone"; NoticeSource.MAIL -> "New mail"; NoticeSource.SYSTEM -> "Woodruff Family" }
                maxWidth = dp(NoticeLook.MAX_TEXT_DP)
                setTextColor(0xFF6FB3E6.toInt()); textSize = NoticeLook.LABEL_SP; typeface = font ?: Typeface.DEFAULT_BOLD
                letterSpacing = 0.04f
                lines(NoticeLook.LABEL_SP, NoticeLook.LABEL_LINE_SP)
            })
            addView(TextView(app).apply {
                maxWidth = dp(NoticeLook.MAX_TEXT_DP)
                text = n.title; setTextColor(0xFFF2F4F7.toInt()); textSize = NoticeLook.TITLE_SP
                maxLines = NoticeLook.TITLE_LINES; ellipsize = android.text.TextUtils.TruncateAt.END
                typeface = font ?: Typeface.DEFAULT_BOLD
                lines(NoticeLook.TITLE_SP, NoticeLook.TITLE_LINE_SP)
            })
            if (n.body.isNotBlank()) addView(TextView(app).apply {
                maxWidth = dp(NoticeLook.MAX_TEXT_DP)
                text = n.body; setTextColor(0xFFB8C2CF.toInt()); textSize = NoticeLook.BODY_SP
                maxLines = NoticeLook.BODY_LINES; ellipsize = android.text.TextUtils.TruncateAt.END
                typeface = fontBody ?: Typeface.DEFAULT
                lines(NoticeLook.BODY_SP, NoticeLook.BODY_LINE_SP)
            })
        }
        val card = LinearLayout(app).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            // Compact, the same size as in Woodruff and over a film (NoticeLook).
            setPadding(dp(NoticeLook.PAD_H_DP), dp(NoticeLook.PAD_V_DP), dp(NoticeLook.PAD_H_DP), dp(NoticeLook.PAD_V_DP))
            background = GradientDrawable().apply {
                cornerRadius = dp(NoticeLook.CORNER_DP).toFloat()
                setColor(0xF20E1726.toInt())
                setStroke(dp(1), 0x33FFFFFF)
            }
            addView(words)
            n.picture?.let { addNoticePicture(this, it) }
        }
        // Its window reaches up to the screen's top edge (see-through above the card, which still rests
        // 32 dp down), so the card glides down from that edge, whichever of the two moves it.
        val root = FrameLayout(app).apply {
            setPadding(0, dp(32), 0, 0)
            // Cut off at the window's edge, not at the padding (32 dp down) as a FrameLayout would.
            clipToPadding = false
            // As wide as its longest line (each line stops at MAX_TEXT_DP and wraps), against the right edge.
            addView(card, FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.END))
        }
        // Read now: the app may not have been on screen since the TV's settings last changed.
        AppMotion.refresh(app)
        val glide = if (AppMotion.windowsAnimate || AppMotion.reduced) null else GlidingCard(card, GlidingCard.Way.Drop)
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT,
            // In one of Woodruff's own windows: a panel of it (over its picture, a film's too), which takes no keys.
            if (place != null) WindowManager.LayoutParams.TYPE_APPLICATION_PANEL else overlayType(),
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.END; x = dp(32); y = 0
            windowAnimations = R.style.Animation_TVExplorer_Notice
        }
        try {
            // Already on its way in (from its first frame) when it glides itself.
            glide?.show()
            wm.addView(root, params)
            val shown = Shown(wm, root, card, n, glide, place?.owner)
            current = shown
            up = n
            // Its time up, it glides away.
            val away = Runnable {
                if (current === shown) { current = null; up = null; dismiss = null }
                takeAway(shown)
            }
            dismiss = away
            main.postDelayed(away, n.showMs)
        } catch (e: Exception) {
            // Permission revoked between the check and now, a TV that refuses pop-ups, or a screen of Woodruff's whose
            // window isn't up yet: a regular notification instead (the history list has it either way).
            Notices.systemNotification(app, n)
        }
    }

    /**
     * A camera alert's picture came ([com.woodruff.tvexplorer.nest.AlertPictures]): the card up for that
     * alert takes it beside its words, in place (its window grows to fit), a better one of the same alert in
     * the first one's place. A picture that came late is given time to be looked at ([cardLeftMs]: a ring's
     * 25 s is as it was).
     */
    internal fun picture(p: Shelved<Bitmap>) = main.post {
        val s = current ?: return@post
        val alert = s.notice.alert ?: return@post
        if (!cardTakes(alert, s.pictureFor, s.pictureRank, p)) return@post
        if (s.pictureFor != null) clearNoticePicture(s.card)
        s.pictureFor = p.alert
        s.pictureRank = p.rank
        addNoticePicture(s.card, p.picture)
        val away = dismiss ?: return@post
        val now = SystemClock.elapsedRealtime()
        main.removeCallbacks(away)
        main.postDelayed(away, cardLeftMs(s.shownAt, s.notice.showMs, now, now))
    }

    /** Spaces this text's lines [lineSp] apart, as the in-app card does (for its [sizeSp] text). */
    private fun TextView.lines(sizeSp: Float, lineSp: Float) {
        val px = android.util.TypedValue.applyDimension(android.util.TypedValue.COMPLEX_UNIT_SP, lineSp - sizeSp, resources.displayMetrics)
        setLineSpacing(px.coerceAtLeast(0f), 1f)
    }

    /**
     * The card up now goes at once, gliding away, if [which] says so of its notice (it's kept in Notifications all the
     * same): the player's own doorbell card coming up under it, the TV switched to the Apple TV, the screen gone off,
     * the ring's camera come on screen.
     */
    internal fun hide(which: (Notice) -> Boolean = { true }) {
        main.post {
            val s = current ?: return@post
            if (!which(s.notice)) return@post
            dismiss?.let { main.removeCallbacks(it) }
            dismiss = null
            current = null
            up = null
            takeAway(s)
        }
    }

    /**
     * [owner] (one of Woodruff's screens, or its screensaver) is stopping: a card drawn in its window goes with it,
     * at once (a window left on a stopped screen is leaked, and would still be there when it came back). Any thread.
     */
    fun ownerStopped(owner: Any) {
        if (Looper.myLooper() != main.looper) { main.post { ownerStopped(owner) }; return }
        // One gliding away in that window too.
        leaving.filter { it.owner === owner }.forEach { gone -> leaving.remove(gone); runCatching { gone.wm.removeViewImmediate(gone.root) } }
        val s = current?.takeIf { it.owner === owner } ?: return
        dismiss?.let { main.removeCallbacks(it) }
        dismiss = null
        current = null
        up = null
        runCatching { s.wm.removeViewImmediate(s.root) }
    }

    /** Cards gliding away, their windows still up (main thread only): [ownerStopped] takes its own at once. */
    private val leaving = ArrayList<Shown>()

    /** Off the screen: its window goes (and its animation glides it away), or its card glides out first. */
    private fun takeAway(s: Shown) {
        val wm = s.wm
        val glide = s.glide
        if (glide == null) { runCatching { wm.removeView(s.root) }; return }
        leaving.add(s)
        glide.hide { leaving.remove(s); runCatching { wm.removeView(s.root) } }
        // Whatever happens to the glide, the window never stays (removing it twice does nothing).
        main.postDelayed({ leaving.remove(s); runCatching { wm.removeView(s.root) } }, TvMotion.DismissMs + 1_000L)
    }

    /**
     * The window type for drawing over other apps. TYPE_APPLICATION_OVERLAY only exists from
     * Android 8; Android 7 TVs (some older Fire TV sticks) need the older TYPE_PHONE, or the card
     * never shows.
     */
    @Suppress("DEPRECATION")
    private fun overlayType(): Int =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        else WindowManager.LayoutParams.TYPE_PHONE
}

/**
 * A camera alert's picture ([bitmap]: decoded, sized and rounded already, so it's drawn as it is) at the
 * start of a notice [card] (a horizontal row of the picture and the words): over other apps here, and the
 * player's doorbell card. The card's edge beside it is as far as above and below it ([NoticeLook]).
 */
internal fun addNoticePicture(card: LinearLayout, bitmap: Bitmap) {
    val d = card.resources.displayMetrics.density
    card.addView(
        ImageView(card.context).apply { setImageBitmap(bitmap); scaleType = ImageView.ScaleType.FIT_XY },
        0,
        LinearLayout.LayoutParams(bitmap.width, bitmap.height).apply { rightMargin = (NoticeLook.PICTURE_GAP_DP * d).toInt() },
    )
    card.setPadding((NoticeLook.PICTURE_INSET_DP * d).toInt(), card.paddingTop, card.paddingRight, card.paddingBottom)
}

/** [card] without a picture again ([addNoticePicture]): as a notice is with none. */
internal fun clearNoticePicture(card: LinearLayout) {
    if (card.childCount > 1 && card.getChildAt(0) is ImageView) card.removeViewAt(0)
    val d = card.resources.displayMetrics.density
    card.setPadding((NoticeLook.PAD_H_DP * d).toInt(), card.paddingTop, card.paddingRight, card.paddingBottom)
}
