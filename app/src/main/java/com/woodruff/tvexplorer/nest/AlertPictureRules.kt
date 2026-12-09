package com.woodruff.tvexplorer.nest

import kotlin.math.abs
import kotlin.math.roundToInt

// A camera alert's picture, kept apart from Android so its rules can be unit-tested: which alert a
// picture from the family's Mac is for, how many are kept and for how long, and its size on a card.

/**
 * A camera alert, as its picture is matched to it: the camera's resource name, what was seen ([kind]:
 * "doorbell", "person", "motion"…), the visit and the event it belongs to (Nest's eventSessionId and
 * eventId, null when not known) and when it happened ([at], ms since 1970: Google's time when the
 * message says it, else this TV's when the alert came).
 */
data class CameraAlert(val camera: String, val kind: String, val session: String?, val event: String?, val at: Long)

/** A [CameraAlert] from what another device sent: a blank visit or event is none (an event's id is cleaned as a visit's). */
internal fun cameraAlert(camera: String, kind: String, session: String?, event: String?, at: Long): CameraAlert =
    CameraAlert(camera.trim(), kind.trim(), cleanSession(session), cleanSession(event), at)

/**
 * The kind of a vehicle the family's Mac saw on a camera's stream (Vehicle Alerts, on the Mac): Google sends no event
 * for one, so the Mac's picture of it is all a TV hears, and its card goes up from that.
 */
internal const val VEHICLE = "vehicle"

/** What a vehicle's picture from the family's Mac does on a TV ([vehicleCard]). */
internal enum class VehicleCard {
    /** A "Vehicle seen" card, as a person's. */
    SHOWN,
    /** Kept in Notifications with when it happened, with no card and no chime: it came long after ([LATE_ALERT_MS]). */
    KEPT,
    /** Nothing: this TV shows no camera alerts. */
    NONE,
}

/**
 * What the picture of a vehicle seen at [at] (the Mac's clock) does on a TV at [now] (its own): a card where camera
 * alerts are on ([alertsOn]: the TV listens itself or hears them through another), unless it came over two minutes
 * after, which is only kept, as an event Google delivers late is. One that doesn't say when (0) happened now.
 */
internal fun vehicleCard(alertsOn: Boolean, at: Long, now: Long): VehicleCard = when {
    !alertsOn -> VehicleCard.NONE
    at > 0 && now - at > LATE_ALERT_MS -> VehicleCard.KEPT
    else -> VehicleCard.SHOWN
}

/** How long a picture waits for its alert's card, and how many wait at most (the oldest go first). */
internal const val PICTURE_KEEP_MS = 3 * 60_000L
internal const val PICTURE_MAX = 10

/** An alert that names neither its visit nor its event takes a picture of its camera from this close to it. */
internal const val PICTURE_NEAR_MS = 2 * 60_000L

/**
 * Whether the picture the Mac took for [picture] (the alert it was taken for) is [alert]'s: one of the
 * same visit, else of the same event. An alert that names its visit or its event takes no other (another
 * visit on the same camera is someone else); one that names neither (passed on by a TV too old to say)
 * takes its camera's picture from within 2 minutes of it.
 */
internal fun pictureFits(picture: CameraAlert, alert: CameraAlert): Boolean {
    val visit = alert.session
    val event = alert.event
    if (visit != null && visit == picture.session) return true
    if (event != null && event == picture.event) return true
    if (visit != null || event != null) return false
    return picture.camera == alert.camera && abs(picture.at - alert.at) <= PICTURE_NEAR_MS
}

/**
 * Whether two pictures are one sent twice (by the family's Mac and passed on by a linked TV): taken for the
 * same event; else, when neither says its event, for the same visit on the same camera; else (a vehicle the
 * Mac saw itself, which says neither) of the same camera, kind and moment.
 */
internal fun samePicture(a: CameraAlert, b: CameraAlert): Boolean = when {
    a.event != null || b.event != null -> a.event == b.event
    a.session != null || b.session != null -> a.session == b.session && a.camera == b.camera
    else -> a.camera == b.camera && a.kind == b.kind && a.at == b.at
}

/**
 * A picture waiting for its alert: the alert it was taken for, whether it's cut to who or what was seen
 * ([cropped]), when it came ([got], ms by this TV's clock) and the picture itself. [rank]: how good a
 * picture of that alert the Mac says it is (0 from a Mac too old to say): a better one that follows takes
 * its place. [jpeg]: the picture as it came, for the doorbell's view, which shows it larger than a card
 * does. [taken]: when the picture itself was taken (ms since 1970; 0 when the Mac doesn't say).
 */
internal class Shelved<T>(
    val alert: CameraAlert, val cropped: Boolean, val got: Long, val picture: T,
    val rank: Int = 0, val jpeg: ByteArray? = null, val taken: Long = 0L,
)

/**
 * Whether a card for [alert] takes the picture [p], showing now the one taken for [shownFor] at [shownRank]
 * (null: it shows none): one that fits it ([pictureFits]), when it has none; or the same picture again,
 * better (the Mac's later, sharper one: the same one passed on by a linked TV isn't); or one taken for the
 * card's own event when the one it shows was taken for another event of the same visit (a ring's card that
 * came up with the picture of the person seen a moment before).
 */
internal fun cardTakes(alert: CameraAlert, shownFor: CameraAlert?, shownRank: Int, p: Shelved<*>): Boolean {
    if (!pictureFits(p.alert, alert)) return false
    if (shownFor == null) return true
    if (samePicture(shownFor, p.alert)) return p.rank > shownRank
    return alert.event != null && p.alert.event == alert.event && shownFor.event != alert.event
}

/**
 * Of [pictures], the one [alert]'s card shows: of those that fit it ([pictureFits]), the one taken for its
 * own event, then one of its kind, a close-up, the nearest in time, the newest. Null when none fits.
 */
internal fun <T> bestPicture(alert: CameraAlert, pictures: Collection<Shelved<T>>): Shelved<T>? =
    pictures.filter { pictureFits(it.alert, alert) }.maxWithOrNull(
        compareBy<Shelved<T>> { alert.event != null && it.alert.event == alert.event }
            .thenBy { it.alert.kind == alert.kind }
            .thenBy { it.cropped }
            .thenByDescending { abs(it.alert.at - alert.at) }
            .thenBy { it.got },
    )

/**
 * The last pictures from the family's Mac, each waiting [keepMs] (3 minutes) for its alert's card, [max]
 * (10) at most: the oldest goes first. Pictures come on the server's threads and cards ask on others.
 */
internal class PictureShelf<T>(private val max: Int = PICTURE_MAX, private val keepMs: Long = PICTURE_KEEP_MS) {
    private val items = ArrayList<Shelved<T>>()

    /**
     * Keeps [item], unless it's kept already ([samePicture]) and no better ([Shelved.rank]): true when it's kept
     * now (a better one in the place of the one kept). [now] is this TV's clock, as [Shelved.got] is.
     */
    @Synchronized
    fun add(item: Shelved<T>, now: Long): Boolean {
        prune(now)
        val at = items.indexOfFirst { samePicture(it.alert, item.alert) }
        if (at >= 0) {
            if (item.rank <= items[at].rank) return false
            items[at] = item
            return true
        }
        items += item
        while (items.size > max) items.removeAt(0)
        return true
    }

    /** The picture [alert]'s card shows at [now] ([bestPicture]), if one came. */
    @Synchronized
    fun find(alert: CameraAlert, now: Long): Shelved<T>? {
        prune(now)
        return bestPicture(alert, items)
    }

    /** The newest picture of [camera] kept at [now], whatever alert it was taken for. */
    @Synchronized
    fun newest(camera: String, now: Long): Shelved<T>? {
        prune(now)
        return items.filter { it.alert.camera == camera }.maxByOrNull { it.got }
    }

    /** How many wait at [now]. */
    @Synchronized
    fun count(now: Long): Int {
        prune(now)
        return items.size
    }

    private fun prune(now: Long) {
        items.removeAll { now - it.got !in 0..keepMs }
    }
}

// ---- Its size on a card -------------------------------------------------------------------------

/** A size in pixels: a card's picture, or the part of a picture it shows. */
internal data class PictureSize(val width: Int, val height: Int)

/** The narrowest and widest a card's picture is: square (a close-up is square to 4:3) to 16:9 (a camera's whole picture). */
internal const val PICTURE_MIN_ASPECT = 1f
/**
 * Whether an alert's picture from the family's Mac may stand in the corner of the doorbell's view while its camera
 * connects: taken at [taken] (0: the Mac didn't say) for an alert that happened at [alertAt] (both Google's and the
 * Mac's time), and come [cameAgoMs] before the view looked. Only one from the moment: taken as the alert happened
 * (the Mac's first picture can be the camera's kept still, minutes old, which could be taken for the visitor) and
 * come within the last minute. A view that opens on black "Connecting…" had the visitor's picture all along.
 */
internal fun stillOfTheVisit(taken: Long, alertAt: Long, cameAgoMs: Long): Boolean =
    taken > 0 && taken >= alertAt - 30_000 && cameAgoMs in 0..60_000

internal const val PICTURE_MAX_ASPECT = 16f / 9f

/** A [width] × [height] picture's box on a card, [boxHeight] high: as wide as the picture is at that height, square to 16:9. */
internal fun pictureBox(width: Int, height: Int, boxHeight: Int): PictureSize {
    val aspect = if (width > 0 && height > 0) (width.toFloat() / height).coerceIn(PICTURE_MIN_ASPECT, PICTURE_MAX_ASPECT) else PICTURE_MAX_ASPECT
    return PictureSize((boxHeight * aspect).roundToInt(), boxHeight)
}

/** The part of a [width] × [height] picture its box shows: all of it, unless it's narrower than square or wider than 16:9 (then its middle). */
internal fun pictureCrop(width: Int, height: Int): PictureSize {
    if (width <= 0 || height <= 0) return PictureSize(width, height)
    val aspect = width.toFloat() / height
    return when {
        aspect > PICTURE_MAX_ASPECT -> PictureSize((height * PICTURE_MAX_ASPECT).roundToInt(), height)
        aspect < PICTURE_MIN_ASPECT -> PictureSize(width, (width / PICTURE_MIN_ASPECT).roundToInt())
        else -> PictureSize(width, height)
    }
}

/** How much a picture [height] high is shrunk as it's decoded for a box [boxHeight] high: by halves, never below the box. */
internal fun pictureSample(height: Int, boxHeight: Int): Int {
    var sample = 1
    while (boxHeight > 0 && height / (sample * 2) >= boxHeight) sample *= 2
    return sample
}
