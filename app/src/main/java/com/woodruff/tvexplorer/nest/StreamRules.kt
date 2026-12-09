package com.woodruff.tvexplorer.nest

import com.woodruff.tvexplorer.util.isNetworkFailure

// A camera stream's rules, kept apart from WebRTC and the network so they can be unit-tested: when
// a picture counts as live, when a stream is stuck and is made again, how long it waits between
// tries, and how long it waits for the TV's network addresses before asking Google for a stream.
// Times are SystemClock.elapsedRealtime() milliseconds (a TV's wall clock can jump after standby).

/** No frame for this long: the picture holds and its views say "Reconnecting…". */
internal const val STALL_AFTER_MS = 3_000L

/** No frame for this long after frames came: the connection is dropped and made again. */
internal const val DROP_AFTER_MS = 15_000L

/**
 * No first frame this long after Google answered: the connection is dropped and made again. Longer
 * than [DROP_AFTER_MS]: the link to the camera is still being made in that time. (It was set for a battery
 * doorbell waking up; none of the family's cameras runs on battery, and the longer wait costs nothing.)
 */
internal const val FIRST_FRAME_LIMIT_MS = 20_000L

/** Frames for this long without a stall: the stream is well again, and its next problem waits only 5 s. */
internal const val HEALTHY_AFTER_MS = 60_000L

/** Each failure in a row adds this to the wait before the next try... */
internal const val RETRY_STEP_MS = 5_000L

/** ...up to this, so a camera that's off doesn't ask Google for a stream every few seconds. */
internal const val RETRY_MAX_MS = 120_000L

/** How long a stream's views say "Reconnecting…" before "Can’t reach this camera right now". */
internal const val CAMERA_TROUBLE_MS = 30_000L

/**
 * One camera stream's health, judged from its frames: what its views show, when a connection is
 * dropped, and how long the next try waits. A connection that's up counts for nothing until its
 * frames come: it's [CameraStream.Status.Live] only while they do. A stall or a dropped connection
 * counts as a failure, and the wait before the next try only shortens again once frames have flowed
 * for [HEALTHY_AFTER_MS], so a camera that connects but never sends a picture (a weak doorbell
 * uplink) can't make the TV ask Google for a new stream every few seconds and trip the rate limit
 * every camera shares. Not thread-safe: the stream's own coroutine alone uses it.
 */
internal class StreamHealth {
    /** Failures in a row since frames last flowed for [HEALTHY_AFTER_MS]. */
    var failures = 0
        private set

    /** When the current trouble began (the frozen picture's last frame, or the first failure); 0: none. */
    private var troubleSince = 0L

    /** Since when frames have come without a stall; 0: they aren't coming. */
    private var flowingSince = 0L

    /** What the views show while a connection is being made: the first time, or again after trouble. */
    fun connecting(): CameraStream.Status =
        if (troubleSince == 0L) CameraStream.Status.Connecting else CameraStream.Status.Reconnecting(troubleSince)

    /**
     * The connection Google answered at [answeredAt], its first frame at [firstFrame] and its latest at
     * [lastFrame] (0: none yet), at [now]: what its views show, or null when it should be dropped (no
     * picture for too long). Then call [failed].
     */
    fun judge(now: Long, answeredAt: Long, firstFrame: Long, lastFrame: Long): CameraStream.Status? {
        if (firstFrame == 0L || lastFrame == 0L) return if (now - answeredAt >= FIRST_FRAME_LIMIT_MS) null else connecting()
        val gap = now - lastFrame
        return when {
            gap < STALL_AFTER_MS -> {
                troubleSince = 0L
                if (flowingSince == 0L) flowingSince = now
                if (now - flowingSince >= HEALTHY_AFTER_MS) failures = 0
                CameraStream.Status.Live
            }
            gap < DROP_AFTER_MS -> {
                flowingSince = 0L
                if (troubleSince == 0L) troubleSince = lastFrame
                CameraStream.Status.Stalled(troubleSince)
            }
            else -> null
        }
    }

    /** The connection failed, or was dropped, at [now]: what the views show until the next try. */
    fun failed(now: Long): CameraStream.Status {
        failures++
        flowingSince = 0L
        if (troubleSince == 0L) troubleSince = now
        return CameraStream.Status.Reconnecting(troubleSince)
    }

    /** The wait before the next try: 5 s more for each failure in a row, at most 2 minutes. */
    fun pauseMs(): Long = minOf(RETRY_MAX_MS, RETRY_STEP_MS * failures.coerceAtLeast(1))
}

/** When the trouble a stream's views show began ([CameraStream.Status.Stalled], [CameraStream.Status.Reconnecting]); 0 for none. */
internal fun troubleSince(status: CameraStream.Status): Long = when (status) {
    is CameraStream.Status.Stalled -> status.since
    is CameraStream.Status.Reconnecting -> status.since
    else -> 0L
}

/**
 * Whether renewing Google's stream failing with [e] is worth telling Google to stop the old session
 * before a new one is asked for. Not after Google said "too many requests" (another command would add
 * to it), nor when the network failed (it can't reach Google either, and would only hold up the next
 * try); and a dropped connection or a stall never stops the session (it ends by itself in a few minutes).
 */
internal fun stopsOldSession(e: Throwable): Boolean = e !is RateLimited && !isNetworkFailure(e)

// ---- Renewing Google's session ------------------------------------------------------------------

/**
 * How long to wait before asking Google again to extend a stream's session, after [failures] tries in a row that it
 * couldn't take just now ("too many requests", or Google out of reach: not a refusal, [stopsOldSession]): 20 s, twice;
 * null after that, when the connection is dropped and made again. The session is extended a minute before it ends, so
 * both tries fit, and a picture that had a minute left keeps it: one refused extend used to drop it at once.
 */
internal fun extendRetryMs(failures: Int): Long? = if (failures in 1..2) 20_000L else null

// ---- One stream starting at a time --------------------------------------------------------------

/** New streams start this far apart on one TV. */
internal const val START_GAP_MS = 2_000L

/** The doorbell's view, refused once: asked again this soon (it is who's at the door), before the minute. */
internal const val RING_FIRST_COOLDOWN_MS = 15_000L

/**
 * How long every camera on this TV holds off after Google says "too many requests" for the [strikes]th time running:
 * a minute, as Google counts its limit by the minute, and two from the third time on. (It doubled up to eight minutes:
 * a doorbell's view opened in that time said "Connecting…" for all of them.) While the doorbell's own view is up
 * ([ring]) the first refusal waits 15 s: every device in the house asks Google at a ring, and the view that shows who
 * is there shouldn't be the one parked for a minute by it.
 */
internal fun cooldownMs(strikes: Int, ring: Boolean = false): Long = when {
    ring && strikes <= 1 -> RING_FIRST_COOLDOWN_MS
    strikes <= 2 -> 60_000L
    else -> 120_000L
}

/**
 * Camera commands a minute before a tile's start waits: Google counts every start, renewal and stop against one
 * limit by the minute (ten, for the whole household's sign-in: the other TVs, the Mac's pictures and the phones among
 * them), so spacing them a few seconds apart changes nothing; the count does. This TV's own, and what the linked TVs
 * and the family's Mac say they spent ([GateTimes.heard], CommandCount): the two left are for whoever says nothing.
 */
internal const val MINUTE_BUDGET = 8

/**
 * A stop is sent only while fewer commands than this went out in the last minute: with more, the session is left to
 * end by itself (Google ends it within five minutes) and the room is kept for the starts that follow. Leaving a
 * screen of six tiles and coming back sent six stops and six starts at once.
 */
internal const val STOP_ROOM = 4

/**
 * "One at a time": the live tile moves on this often. Each move is one start and nothing else: the stream it leaves
 * is closed here and Google isn't told to stop it ([sendsStop]), so its session ends by itself within five minutes,
 * and it moves on before a renewal is due. That is one command every two minutes, half what four live tiles'
 * renewals cost. (With the stop it used to send as well, it cost the same as they do.)
 */
internal const val ROTATE_EVERY_MS = 120_000L

/**
 * Whether "one at a time" just moved on: the live tile was [was] and is [now], another camera. Not as the tiles
 * start or stop being live (either is null), when a stream that closes is any other closing stream.
 */
internal fun movedOn(was: String?, now: String?): Boolean = was != null && now != null && was != now

/**
 * Whether a closing stream tells Google to stop its [session]: there is one, the close [asked] for it (not "one at a
 * time" moving on: [movedOn]) and the minute has [room] ([GateTimes.stopNow], asked last, as it counts the stop). A
 * stop that isn't sent costs nothing: Google ends the session by itself within five minutes, and none of the
 * family's cameras runs on battery.
 */
internal fun sendsStop(session: String?, asked: Boolean, room: () -> Boolean): Boolean = session != null && asked && room()

private const val MINUTE_MS = 60_000L

/** The most commands kept for one other device (Google's own limit is ten a minute: more is a mistake), and the most devices. */
private const val HEARD_MAX = 20
private const val HEARD_FROM_MAX = 12

/**
 * The same commands told twice (by the device itself and passed on by a TV between) differ by how long each telling
 * took to arrive: a telling whose newest command is within this of the one known is of the same moment.
 */
private const val SAME_MOMENT_MS = 1_500L

/**
 * When this TV may next ask Google for a stream, shared by every camera on it: starts go [START_GAP_MS] apart, after
 * "too many requests" all of them wait it out together ([cooldownMs]) instead of each trying by itself, and a tile's
 * start waits while [MINUTE_BUDGET] commands went out in the last minute: this TV's, and those the rest of the
 * household said it sent ([heard]). Times are a steady clock's (SystemClock.elapsedRealtime: the TV's own steps as it
 * wakes, and a wait ended early or ran on). Any thread.
 */
internal class GateTimes {
    private var nextStart = 0L
    private var cooldownUntil = 0L
    private var strikes = 0
    /** When each command of the last minute went out, oldest first. */
    private val sent = ArrayDeque<Long>()
    /**
     * What the rest of the household sent in the last minute, by who (a linked TV's id, the family's Mac's): when each
     * command went out by this TV's clock, oldest first ([heard]).
     */
    private val others = HashMap<String, LongArray>()
    /** Which TV told this one what it knows of each of [others], where one did ([heard]'s via): it isn't told it back. */
    private val tellers = HashMap<String, String>()

    /** How long until the last minute has room for another command at [now]; 0: it has. */
    private fun fullForMs(now: Long, room: Int): Long {
        val all = household(now)
        return if (all.size < room) 0L else all[all.size - room] + MINUTE_MS - now
    }

    /** Every command of the last minute this TV knows of at [now], its own and the others', oldest first. What's older is forgotten. */
    private fun household(now: Long): LongArray {
        while (sent.isNotEmpty() && now - sent.first() >= MINUTE_MS) sent.removeFirst()
        others.entries.removeAll { it.value.isEmpty() || now - it.value.last() >= MINUTE_MS }
        tellers.keys.retainAll(others.keys)
        if (others.isEmpty()) return sent.toLongArray()
        val all = ArrayList<Long>(sent)
        for (at in others.values) for (t in at) if (now - t < MINUTE_MS) all += t
        all.sort()
        return all.toLongArray()
    }

    /**
     * Everything this TV knows of the last minute at [now], for telling another device: its own commands under [me]
     * and each other device's under its own name, each as how long ago it went out (ms; clocks differ, ages don't).
     * A device with none isn't listed.
     *
     * Told to the linked TV [to], its own commands are left out, and so is what it told this TV itself ([heard]'s
     * via): it knows those. Answering a device that just told [has], what that shows it knows already is left out
     * too, so its own commands aren't sent back to it: only what would be news to it ([isNews]) is.
     */
    @Synchronized fun known(me: String, now: Long, to: String? = null, has: Map<String, List<Long>> = emptyMap()): Map<String, List<Long>> {
        household(now)
        val all = LinkedHashMap<String, List<Long>>()
        if (sent.isNotEmpty()) all[me] = sent.map { now - it }
        for ((who, at) in others) {
            if (who == me || (to != null && (who == to || tellers[who] == to))) continue
            at.filter { now - it < MINUTE_MS }.takeIf { it.isNotEmpty() }?.let { list -> all[who] = list.map { now - it } }
        }
        for ((who, ages) in has) {
            val mine = all[who] ?: continue
            if (!isNews(mine.map { now - it }.sorted(), times(ages, now))) all.remove(who)
        }
        return all
    }

    /** [ages] at [now] as times on this TV's clock, oldest first: those of the last minute, the newest [HEARD_MAX]. */
    private fun times(ages: List<Long>, now: Long): List<Long> =
        ages.asSequence().filter { it in 0 until MINUTE_MS }.map { now - it }.sorted().toList().takeLast(HEARD_MAX)

    /**
     * Whether the commands [at] tell more than [had] (both times, oldest first): a newer command, or more at the same
     * moment. A telling passed on by another TV can be older than the device's own, which is no news.
     */
    private fun isNews(at: List<Long>, had: List<Long>): Boolean {
        if (at.isEmpty()) return false
        if (had.isEmpty()) return true
        val newer = at.last() - had.last()
        return newer > SAME_MOMENT_MS || (newer >= -SAME_MOMENT_MS && at.size > had.size)
    }

    /**
     * [from] (another TV, the family's Mac) sent commands [ages] ms ago, as it or a TV between told at [now]. Kept
     * when it tells of a newer command than what's known of [from], or of more at the same moment ([isNews]). Whether
     * it changed what this TV knows (then it's worth passing on). [via]: the linked TV whose answer said so, which
     * isn't told it back ([known]).
     */
    @Synchronized fun heard(from: String, ages: List<Long>, now: Long, via: String? = null): Boolean {
        household(now)
        val at = times(ages, now)
        if (at.isEmpty() || from.isBlank()) return false
        val had = others[from]?.filter { now - it < MINUTE_MS }.orEmpty()
        if (had.isEmpty()) {
            if (from !in others && others.size >= HEARD_FROM_MAX) return false
        } else if (!isNews(at, had)) return false
        others[from] = at.toLongArray()
        if (via != null) tellers[from] = via else tellers.remove(from)
        return true
    }

    /**
     * Counts what [told] says each device sent ([heard]), but for this TV's own ([me]): nobody knows those better.
     * Whether any of it was news.
     */
    @Synchronized fun take(me: String, told: Map<String, List<Long>>, now: Long, via: String? = null): Boolean {
        var news = false
        for ((who, ages) in told) if (who != me && heard(who, ages, now, via)) news = true
        return news
    }

    /** A renewal (or a stop that has to go) went out at [now]: counted. */
    @Synchronized fun spent(now: Long) { fullForMs(now, MINUTE_BUDGET); sent.addLast(now) }

    /** Whether a stop goes out at [now] ([STOP_ROOM]); counted when it does. */
    @Synchronized fun stopNow(now: Long): Boolean {
        if (fullForMs(now, STOP_ROOM) > 0) return false
        sent.addLast(now)
        return true
    }

    /**
     * How long a start must still wait at [now]; 0: it goes now, and is counted. [urgent]: the doorbell's own view is
     * up, and its start doesn't wait for room in a busy minute. Asked again after each wait, as
     * "too many requests" may have come meanwhile: a start that had already waited went through into it, was
     * refused too, and doubled the wait for everyone.
     */
    @Synchronized fun turn(now: Long, urgent: Boolean = false): Long {
        val wait = maxOf(nextStart, cooldownUntil) - now
        if (wait > 0) return wait
        // A busy minute: a tile waits for room. Not the doorbell's own view ([urgent]): who is at the door goes first.
        val full = fullForMs(now, MINUTE_BUDGET)
        if (full > 0 && !urgent) return full
        // A start after a cooldown that has ended: start forgiving.
        if (cooldownUntil != 0L) { strikes = maxOf(0, strikes - 1); cooldownUntil = 0L }
        nextStart = now + START_GAP_MS
        sent.addLast(now)
        return 0L
    }

    /** Google said "too many requests" at [now]; [ring]: while the doorbell's own view was up. */
    @Synchronized fun limited(now: Long, ring: Boolean = false) {
        strikes = minOf(strikes + 1, 3)
        cooldownUntil = now + cooldownMs(strikes, ring)
    }

    /** How much longer the cooldown after "too many requests" lasts at [now]; 0: none. */
    @Synchronized fun coolingMs(now: Long): Long = (cooldownUntil - now).coerceAtLeast(0L)
}

// ---- The TV's network addresses -----------------------------------------------------------------

/** How long to wait for a public address after the first local one is found. */
internal const val LOCAL_GRACE_MS = 500L

/** Never wait longer than this for the TV's network addresses. */
internal const val ADDRESS_LIMIT_MS = 3_000L

/** Why the wait for the TV's network addresses ended (the smoothness report says). */
internal enum class AddressesEnd(val words: String) {
    /** A public address (seen from outside the home network), the one Google needs, for every part of the offer. */
    PUBLIC("public"),
    /** Every network was asked and answered. */
    ALL("all"),
    /** Only local addresses after [LOCAL_GRACE_MS]: sent as they are. */
    LOCAL("local only"),
    /** [ADDRESS_LIMIT_MS] passed. */
    LIMIT("3 s limit"),
}

/**
 * Waiting for this TV's network addresses (WebRTC's ICE candidates) before the offer goes to Google,
 * which takes none found later. Waiting for every network to answer could take the full 3 s where
 * one never does (broken IPv6, some VPN set-ups): so it ends once there's a public address for every
 * part of the offer, or [LOCAL_GRACE_MS] after the first local one, or once every network has
 * answered, and never later than [ADDRESS_LIMIT_MS] after it [begin]s. (Until Google's answer joins
 * them into one, the sound, the picture and the data channel each ask for addresses of their own, a
 * few milliseconds apart: the first public address alone would leave the others' out.) No network is
 * left out (a VPN on the TV may be the only way out). Its callbacks come on WebRTC's signaling
 * thread, its checks on the stream's own: synchronized.
 */
internal class AddressWait {
    private var startedAt = -1L
    private var firstLocalAt = 0L
    /** The parts of the offer (by their index) that have a local address, and those with a public one. */
    private val local = HashSet<Int>()
    private val public = HashSet<Int>()

    /** Why it ended; null while it goes on. */
    var end: AddressesEnd? = null
        @Synchronized get
        private set

    /** Asking for the addresses starts now ([now]). */
    @Synchronized fun begin(now: Long) {
        if (startedAt < 0) startedAt = now
    }

    /**
     * An address of [type] ("host", "srflx"…, from [candidateType]) was found at [now], for the part
     * of the offer at index [part] (WebRTC's sdpMLineIndex).
     */
    @Synchronized fun found(type: String?, now: Long, part: Int = 0) {
        if (end != null) return
        when (type) {
            "srflx" -> public += part
            "host" -> {
                local += part
                if (firstLocalAt == 0L) firstLocalAt = now
            }
        }
        if (public.isNotEmpty() && public.containsAll(local)) end = AddressesEnd.PUBLIC
    }

    /** Every network has answered. */
    @Synchronized fun complete() {
        if (end == null) end = AddressesEnd.ALL
    }

    /** How much longer to wait at [now] (0 or less: it's over, and [end] says why). */
    @Synchronized fun left(now: Long): Long {
        if (end != null) return 0L
        val start = if (startedAt < 0) now else startedAt
        val limit = start + ADDRESS_LIMIT_MS
        val local = if (firstLocalAt > 0) firstLocalAt + LOCAL_GRACE_MS else Long.MAX_VALUE
        val left = minOf(limit, local) - now
        if (left <= 0) end = if (local <= limit) AddressesEnd.LOCAL else AddressesEnd.LIMIT
        return left
    }
}

private val CANDIDATE_TYPE = Regex(" typ ([a-z]+)")

/** The kind of a network address WebRTC found ("host", "srflx", "prflx", "relay"), from its SDP line; null if it doesn't say. */
internal fun candidateType(sdp: String?): String? = sdp?.let { CANDIDATE_TYPE.find(it)?.groupValues?.get(1) }
