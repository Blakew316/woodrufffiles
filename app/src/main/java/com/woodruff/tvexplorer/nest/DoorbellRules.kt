package com.woodruff.tvexplorer.nest

import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

// The doorbell's rules, kept apart from Android and the network so they can be unit-tested:
// what Google's messages say, which of them are news, how a TV's own subscription is named and
// made, how Settings describes the doorbell, and where a ring's camera opens.

// ---- What Google's messages say -----------------------------------------------------------------

/** One event in a message from Google: a doorbell press, or a person or motion seen. */
internal data class CameraEvent(
    /** The camera or doorbell's resource name: enterprises/{project}/devices/{id}. */
    val camera: String,
    /** "doorbell", "person" or "motion". */
    val kind: String,
    /**
     * The visit it belongs to (Nest's eventSessionId): every message about one visit carries the
     * same one. Null from devices that don't say.
     */
    val session: String?,
    /** When it happened, by Google's clock; null when the message doesn't say. */
    val at: Long?,
    /** The event's own id (Nest's eventId), which the family's Mac names its picture of it by; null when it doesn't say. */
    val event: String? = null,
)

/** The events Woodruff announces, by Google's names, the press first. */
private val EVENT_KINDS = linkedMapOf(
    "sdm.devices.events.DoorbellChime.Chime" to "doorbell",
    "sdm.devices.events.CameraPerson.Person" to "person",
    "sdm.devices.events.CameraMotion.Motion" to "motion",
)

/**
 * The events in one message ([json]: its data, decoded), the press first, then a person seen, then
 * motion: one message can carry several, and shows one of them ([messageAlert]). Anything else in a
 * message (a clip preview, a sound) is left out.
 */
internal fun cameraEvents(json: String): List<CameraEvent> {
    val event = runCatching { JSONObject(json) }.getOrNull() ?: return emptyList()
    val update = event.optJSONObject("resourceUpdate") ?: return emptyList()
    val events = update.optJSONObject("events") ?: return emptyList()
    val camera = update.optString("name")
    val at = eventTime(event.optString("timestamp"))
    return EVENT_KINDS.mapNotNull { (key, kind) ->
        if (!events.has(key)) return@mapNotNull null
        val about = events.optJSONObject(key)
        val session = about?.optString("eventSessionId")?.trim()?.ifEmpty { null }
        CameraEvent(camera, kind, session, at, about?.optString("eventId")?.trim()?.ifEmpty { null })
    }
}

/**
 * The one alert a message shows: of its [events] (as [cameraEvents] gives them, the press first), the
 * first the family wants ([wanted], by kind). One message is one moment: the person seen with a press is
 * who pressed it, and motion seen with a person is that person moving, so it shows its most specific kind
 * once, not "Person seen" and at once "Motion seen" over it. Null when it wants none of them.
 */
internal fun messageAlert(events: List<CameraEvent>, wanted: (String) -> Boolean): CameraEvent? = events.firstOrNull { wanted(it.kind) }

/** Google's time ("2026-11-02T19:42:05.123Z", always in UTC) in ms since 1970; null when it isn't one. */
internal fun eventTime(s: String?): Long? {
    if (s == null || s.length < 19) return null
    return runCatching {
        SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.US)
            .apply { timeZone = TimeZone.getTimeZone("UTC"); isLenient = false }
            .parse(s.take(19))?.time
    }.getOrNull()
}

/**
 * Whether an event from [at] is a backlog from while the TV was off or asleep, which isn't news any
 * more: it happened over 90 s before this TV began listening as it is now ([since]: Woodruff started
 * listening, the screen came on, or it pulled again after a while it didn't; on Google's clock where
 * Google says the time, [sinceByGoogle]). One that comes late while it was listening (the network down
 * a while, the pull waiting out an error, Google slow to send it, the TV's clock running ahead of
 * Google's) still shows: judged against the time it arrived, every such alert was dropped. One without
 * a time is taken as just now.
 */
internal fun isStale(at: Long?, since: Long): Boolean = at != null && since - at > 90_000

/** An alert Google delivers this long after it happened isn't announced as happening now ([isLate]). */
internal const val LATE_ALERT_MS = 2 * 60_000L

/**
 * Whether an alert from [at] that Google delivered at [google] (its own time for that pull, [googleNow]; 0 when it
 * didn't say) comes too late to announce: over two minutes after it happened, well past any normal delivery. Google
 * keeps one it couldn't deliver for up to ten minutes, and it then chimed, popped up "Person seen", and a ring's
 * opened the camera, as if someone were there now. It's kept in Notifications with when it happened instead: no chime,
 * no card, no camera. Only on Google's clock, both times being Google's: judged by the TV's own (minutes fast after
 * waking, on some) every alert of those minutes was dropped. Apart from [isStale], which is about when this TV began
 * listening.
 */
internal fun isLate(at: Long?, google: Long): Boolean = at != null && google > 0 && google - at > LATE_ALERT_MS

/**
 * How long listening waits after Google answers a pull with [code], for the answers that aren't a person's to fix
 * (401, 403 and 404 are told apart where they're handled): null for Google's own trouble (5xx, 408), tried again as
 * an unreachable Google is, in 5 s, 10 s, then every 15 s ([offlinePauseMs]), and at once when the network comes back
 * or the screen comes on (it was a flat half minute, in which a ring waited); a minute after "too many requests"
 * (429: on a TV's own subscription, hardly ever); half a minute for anything else.
 */
internal fun answerPauseMs(code: Int): Long? = when {
    code >= 500 || code == 408 -> null
    code == 429 -> 60_000L
    else -> 30_000L
}

/**
 * One pull's [messages], each shown ([show], given its "message") and then all acknowledged together
 * ([acknowledge], given their ackIds in order). Shown first: acknowledged first, an alert waited on that round trip
 * to Google, and one Woodruff closed before showing was never sent again. One message going wrong ([failed] hears of
 * it) doesn't keep the rest from showing, and is acknowledged all the same (sent again, it would go wrong again); an
 * acknowledgement that fails is left (Google sends them again, and each is known by its id).
 */
internal suspend fun eachMessage(
    messages: JSONArray, show: suspend (JSONObject) -> Unit, acknowledge: (JSONArray) -> Unit, failed: (String) -> Unit = {},
) {
    val acks = JSONArray()
    for (i in 0 until messages.length()) {
        val m = messages.optJSONObject(i) ?: continue
        runCatching { m.optJSONObject("message")?.let { show(it) } }.onFailure { failed("message: $it") }
        acks.put(m.optString("ackId"))
    }
    runCatching { acknowledge(acks) }.onFailure { failed("acknowledge: ${it.message}") }
}

/**
 * When this TV began listening as it is now, on Google's clock, the one its events' times are on:
 * [google] is Google's time when Pub/Sub answered with the message (the answer's own date, or the
 * message's publishTime when that's later), less [listenedMs], how long the TV had listened by then by
 * its steady clock. So the TV's own clock doesn't matter: one running minutes fast just after waking
 * dropped every alert of those minutes. (publishTime alone can't tell a backlog: Google publishes at
 * once, and a backlog is messages that waited.) Without Google's time (0), the TV's ([tvNow]) stands in.
 */
internal fun sinceByGoogle(google: Long, listenedMs: Long, tvNow: Long): Long = (if (google > 0) google else tvNow) - listenedMs.coerceAtLeast(0)

/**
 * Google's time for a message in a pull Google answered at [answered] (its Date; 0 when it didn't say), the message
 * published at [published] (0 when it doesn't say): the later of the two, for [sinceByGoogle]. Without the answer's
 * time, none (0), so the TV's clock stands in: publishTime alone can't tell a backlog (Google publishes at once, and a
 * backlog is messages that waited), and taken alone it made every backlog look new after waking.
 */
internal fun googleNow(answered: Long, published: Long): Long = if (answered > 0) maxOf(answered, published) else 0L

/**
 * Pub/Sub messages already shown, by id: the last [max], each for [keepMs] (a day). Pub/Sub delivers at
 * least once: a message comes again when its acknowledgement was lost, or when Woodruff stopped between
 * showing it and acknowledging it (a crash, an update); and a message keeps its id in every subscription,
 * so one heard on two (while switching) shows once. Kept in the TV's settings ([saved], [restore]), so a
 * restart doesn't forget them.
 */
internal class SeenMessages(private val max: Int = 300, private val keepMs: Long = 24 * 60 * 60_000L) {
    private val ids = LinkedHashMap<String, Long>()

    /** Whether the message [id] is new at [now] (this TV's clock); if it is, it's noted. A blank id is always new. */
    @Synchronized
    fun add(id: String, now: Long): Boolean {
        if (id.isBlank()) return true
        forgetOld(now)
        if (id in ids) return false
        ids[id] = now
        while (ids.size > max) ids.remove(ids.keys.first())
        return true
    }

    /** As the settings keep them: "time id", one a line, oldest first. */
    @Synchronized
    fun saved(): String = ids.entries.joinToString("\n") { "${it.value} ${it.key}" }

    /** Back from what [saved] gave ([text]; null: nothing kept yet), at [now]: any older than a day are gone. */
    @Synchronized
    fun restore(text: String?, now: Long) {
        ids.clear()
        text?.lineSequence()?.forEach { line ->
            val at = line.substringBefore(' ').toLongOrNull() ?: return@forEach
            val id = line.substringAfter(' ', "").trim()
            if (id.isNotEmpty()) ids[id] = at
        }
        forgetOld(now)
        while (ids.size > max) ids.remove(ids.keys.first())
    }

    private fun forgetOld(now: Long) {
        ids.values.removeAll { now - it > keepMs }
    }
}

/**
 * One visit, one ring. Google sends several messages about one visit (Nest's eventSessionId): a
 * doorbell's press, and about 45 s later the same press again with its clip. A visit rings
 * at most once, and once it has rung, no person or motion card follows it; a person seen before the
 * press still shows, and the press still rings. Each kind shows once per visit, and motion after a
 * person in the same visit is that person moving: no card of its own. It's the same on every TV,
 * whether the event came from its own subscription or from the TV that passed it on, so hearing a
 * visit both ways rings once. Events without a visit (older devices) are always new here: the
 * per-camera pause in [Doorbell.ring] covers them, and only them. The last [max] visits are
 * remembered, each for [keepMs] (a day), and kept in the TV's settings too ([saved], [restore]): a
 * doorbell's follow-up arriving after Woodruff restarted (an update) doesn't ring again.
 */
internal class Visits(private val max: Int = 200, private val keepMs: Long = 24 * 60 * 60_000L) {
    /** A visit: when it was first seen (this TV's clock) and the kinds shown in it. */
    private class Visit(val at: Long, val kinds: MutableSet<String>)

    private val seen = object : LinkedHashMap<String, Visit>() {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Visit>?) = size > max
    }

    /** Whether [kind] seen by [camera] in the visit [session] at [now] is news; if it is, it's noted. */
    @Synchronized
    fun admit(camera: String, session: String?, kind: String, now: Long = System.currentTimeMillis()): Boolean {
        if (session.isNullOrBlank()) return true
        val kinds = seen.getOrPut("$camera|$session") { Visit(now, HashSet()) }.kinds
        if ("doorbell" in kinds || kind in kinds || (kind == "motion" && "person" in kinds)) return false
        kinds += kind
        return true
    }

    /** As the settings keep them: JSON, oldest first. */
    @Synchronized
    fun saved(): String = JSONArray().apply {
        seen.forEach { (visit, v) -> put(JSONObject().put("visit", visit).put("at", v.at).put("kinds", JSONArray(v.kinds.sorted()))) }
    }.toString()

    /** Back from what [saved] gave ([text]; null: nothing kept yet), at [now]: any from over [keepMs] before are gone. */
    @Synchronized
    fun restore(text: String?, now: Long) {
        seen.clear()
        val arr = runCatching { JSONArray(text ?: return) }.getOrNull() ?: return
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val visit = o.optString("visit").takeIf { it.isNotBlank() } ?: continue
            val at = o.optLong("at")
            if (now - at > keepMs) continue
            val list = o.optJSONArray("kinds") ?: continue
            val kinds = (0 until list.length()).map { list.optString(it) }.filterTo(HashSet()) { it in Doorbell.SHOWN_KINDS }
            if (kinds.isNotEmpty()) seen[visit] = Visit(at, kinds)
        }
    }
}

/**
 * The pull waiting on Google now, to cut short from another thread: each pull holds it while it waits ([opened]) and
 * lets go of it ([closed]) only while it's still its own, so a pull from before listening restarted, ending late,
 * never lets go of the one waiting now.
 */
internal class InFlight<T : Any> {
    private val ref = java.util.concurrent.atomic.AtomicReference<T?>(null)
    fun opened(conn: T) = ref.set(conn)
    fun closed(conn: T?) {
        if (conn != null) ref.compareAndSet(conn, null)
    }
    fun now(): T? = ref.get()
}

/**
 * Whether saving the family's subscription starts listening again: only when it [changed], or when nothing listens
 * yet ([listening] false). Unchanged (the phone's Cameras page saved again), the listener goes on, only looking again.
 */
internal fun restartsListening(changed: Boolean, listening: Boolean): Boolean = changed || !listening

/**
 * How long to wait after [tries] pulls in a row that couldn't reach Google (0 for the first): 5 s, 10 s, then every 15 s,
 * or at once when the network comes back. It grew to a minute, and with the Wi-Fi up through an internet outage (no
 * network change to end the wait), the first ring after it came up to a minute late.
 */
internal fun offlinePauseMs(tries: Int): Long = when (tries) {
    0 -> 5_000L
    1 -> 10_000L
    else -> 15_000L
}

/**
 * Whether a ring heard at [heardAt] while the screen was off is announced as it comes on at [wokeAt] (steady clock):
 * within 90 s, as a backlog from while a TV was asleep is ([isStale]). Someone turning the TV on to see who's there
 * gets its chime and its camera or card; a ring from longer ago is only kept in Notifications.
 */
internal fun announcedOnWaking(heardAt: Long, wokeAt: Long): Boolean = wokeAt - heardAt in 0..90_000L

// ---- This TV's own subscription -----------------------------------------------------------------

private val SUBSCRIPTION = Regex("^projects/([^/]+)/subscriptions/([^/]+)$")

/** Whether [name] is a whole Pub/Sub subscription name: projects/{project}/subscriptions/{id}. */
internal fun isSubscription(name: String): Boolean = SUBSCRIPTION.matches(name)

/**
 * This TV's own subscription, made from the family's [shared] one: in the same Cloud project, and
 * named after it and this TV's random id ([tvId]), so a TV always finds its own again:
 * projects/p/subscriptions/doorbell-tv-1a2b3c4d5e6f. Null when [shared] isn't a subscription name.
 * Pub/Sub allows ids of up to 255 characters.
 */
internal fun ownSubscription(shared: String, tvId: String): String? {
    val (project, id) = SUBSCRIPTION.matchEntire(shared.trim())?.destructured ?: return null
    val tv = tvId.lowercase(Locale.ROOT).filter { it in 'a'..'z' || it in '0'..'9' }.take(12)
    if (tv.isEmpty()) return null
    val suffix = "-tv-$tv"
    return "projects/$project/subscriptions/${id.take(255 - suffix.length)}$suffix"
}

/**
 * How a TV's own subscription is made: on the family's [topic], keeping messages 10 minutes (a ring
 * older than that is no news), and gone by itself after a day nobody pulls it, so a TV removed or
 * reset leaves nothing behind (a TV that comes back after that makes it again). Both are Pub/Sub's
 * minimums. The label tells the family, in Google Cloud, where it came from.
 */
/**
 * Whether Google describes the subscription [about] as one that deletes itself when unused: an expiration policy with
 * a time to live (31 days unless chosen otherwise). One with a policy without a time never expires.
 */
internal fun expiresUnused(about: JSONObject): Boolean {
    val policy = about.optJSONObject("expirationPolicy") ?: return !about.has("expirationPolicy")
    return policy.optString("ttl").isNotBlank()
}

/** What sets the subscription [name] never to expire (PATCH on it): an expiration policy without a time to live. */
internal fun neverExpireBody(name: String): JSONObject = JSONObject()
    .put("subscription", JSONObject().put("name", name).put("expirationPolicy", JSONObject()))
    .put("updateMask", "expirationPolicy")

internal fun ownSubscriptionBody(topic: String): JSONObject = JSONObject()
    .put("topic", topic)
    .put("ackDeadlineSeconds", 10)
    .put("messageRetentionDuration", "600s")
    .put("expirationPolicy", JSONObject().put("ttl", OWN_UNUSED_TTL))
    .put("labels", JSONObject().put("made-by", "woodruff-family-tv"))

/**
 * How long a TV's own subscription lasts with nobody pulling it: a week. It was a day (Pub/Sub's least), and a TV in
 * standby over a day came back to "not found": its first pull after waking went to making it again, and what rang
 * in those seconds was lost. A removed TV's now lingers a week instead of a day, holding nothing (messages are kept
 * ten minutes). One made before keeps its day until it's next made.
 */
internal const val OWN_UNUSED_TTL = "604800s"

/**
 * Whether Google's answer [code] to making a TV's own subscription means it won't make one (not
 * allowed, or not in that form): the TV then hears the doorbell as before. Not for a token to renew
 * (401), something missing (404: the family's subscription or its topic, which no TV can use), or
 * Google busy (429, 5xx), which are tried again.
 */
internal fun isRefusal(code: Int): Boolean = code in 400..499 && code != 401 && code != 404 && code != 408 && code != 429

/** Pub/Sub's topic name for a subscription whose topic was deleted: it will never deliver anything. */
internal const val DELETED_TOPIC = "_deleted-topic_"

/** What a TV does when pulling its own subscription fails ([ownPullFailed]). */
internal enum class OwnPullFailure {
    /** Make it again now (which also finds out whether Google still allows it). */
    MAKE_AGAIN,
    /** Make it again in a moment: it was only just made, and Google may take a moment to know it. */
    MAKE_AGAIN_LATER,
    /** Google won't let this TV listen on its own: it hears the doorbell as before. */
    REFUSED,
}

/**
 * Pulling this TV's own subscription failed with [code]: 404, it's gone (it deleted itself after a
 * day unused, or someone did in Google Cloud), or 403, not allowed. [justMade]: within a minute of
 * making it. Not allowed to pull the one Google just let it make is a refusal; anything else, it's
 * made again (and a refusal then shows there).
 */
internal fun ownPullFailed(code: Int, justMade: Boolean): OwnPullFailure = when {
    code == 403 && justMade -> OwnPullFailure.REFUSED
    code == 404 && justMade -> OwnPullFailure.MAKE_AGAIN_LATER
    else -> OwnPullFailure.MAKE_AGAIN
}

/**
 * How long to wait after Google refused this TV's token ([code] 401) at [now], the last refusal
 * having been at [lastAt]: the token is renewed and tried again in 5 s, but a second refusal
 * within a minute isn't a stale token, so it waits [failingMs] rather than renewing it every 5 s.
 */
internal fun unauthorizedPauseMs(now: Long, lastAt: Long, failingMs: Long): Long =
    if (lastAt > 0 && now - lastAt in 0 until 60_000) failingMs else 5_000

/**
 * Whether a pull that timed out after [tookMs] was only a quiet one: Google held it open, with nothing to send, for
 * longer than this TV waits for an answer (70 s), which says nothing about the network. The next pull goes at once. It
 * was taken for "offline", and no pull was open for the 5 to 15 s after: a ring or an alert in that gap came that much
 * late, in every quiet minute and a half. (A connection that couldn't be made gives up after 15 s: still offline.)
 */
internal fun quietPullTimeout(tookMs: Long): Boolean = tookMs >= 60_000L

/** An empty pull that Google held open at least this long was a real long poll: the next one goes at once. */
internal const val LONG_POLL_MS = 2_000L

/**
 * The pause after a pull that brought nothing and took [tookMs]. Google holds an empty pull open a
 * while before answering, so after one it held (at least [LONG_POLL_MS]) the next pull goes at once:
 * a ring that comes in between is heard straight away, not up to 5 s later. One that came back at once
 * waits out the rest of [LONG_POLL_MS], so a Pub/Sub that answers instantly is still asked at most
 * every 2 s.
 */
internal fun emptyPullPauseMs(tookMs: Long): Long = (LONG_POLL_MS - tookMs).coerceIn(0L, LONG_POLL_MS)

/** A visit's id as another TV sent it, kept to a sane length (Nest's are under 100 characters); null for none. */
internal fun cleanSession(session: String?): String? = session?.trim()?.take(200)?.ifEmpty { null }

// ---- How Settings describes the doorbell --------------------------------------------------------

/** What this TV's doorbell listener is doing. */
sealed interface DoorbellListening {
    /** Not pulling: nothing set up, the cameras aren't connected here, the TV is asleep, or not pulled yet. */
    data object Idle : DoorbellListening
    /**
     * Not listening at all: not started (Woodruff waiting for the network, or without its phone connection), stopped
     * with the phone connection, or ended by itself. For over two minutes where the TV is meant to listen, its health
     * says so ([notListeningFor]).
     */
    data object Stopped : DoorbellListening
    /** On this TV's own subscription. */
    data object Own : DoorbellListening
    /** On the family's subscription itself: Google wouldn't make this TV one of its own, and it was set here. */
    data object Shared : DoorbellListening
    /** Google wouldn't make this TV a subscription of its own: it hears the doorbell through another TV. */
    data object Refused : DoorbellListening
    /** Set up, but it can't listen, for a reason a person has to fix: [value] in a word or two, [about] says what to do. */
    data class Failing(val value: String, val about: String) : DoorbellListening
}

/**
 * How this TV hears the doorbell: Settings → Advanced → Doorbell alerts, and the TV health report's
 * "Doorbell alerts" row (its JSON state is [State.id]). [value] is the row's value, [about] its
 * explanation.
 */
data class DoorbellAlerts(val state: State, val value: String, val about: String) {
    enum class State(val id: String) { WATCHING("watching"), THROUGH("through"), OFF("off"), FAILING("failing") }

    /** Something a person has to fix: amber in Settings, and "needs attention" in the health report. */
    val attention: Boolean get() = state == State.FAILING
}

/**
 * Google's own event topics (one for each Device Access project). It stopped sending camera events to them on
 * 30 November 2026: a family still listening on one hears nothing until it makes a topic in its own Google Cloud
 * project and sets that in the Device Access console.
 */
internal const val GOOGLES_TOPICS = "projects/sdm-prod/topics/"

/** Whether [topic] (the family's subscription's, as Google names it) is one of [GOOGLES_TOPICS]. */
internal fun onGooglesTopic(topic: String?): Boolean = topic?.trim()?.startsWith(GOOGLES_TOPICS) == true

/**
 * [DoorbellAlerts] from what this TV knows: whether the family's [subscription] reached it, whether
 * its cameras are connected ([camerasHere]), whether it passes alerts on to TVs linked to it
 * ([relaysOut]), which TV last passed one on to it ([relayFrom]: its name, blank for a TV too old to
 * say, null when none has), what its own listener is doing, and whether the family's subscription is on one
 * of Google's own topics ([googlesTopic], [onGooglesTopic]): listening works, and nothing comes.
 * Offline never changes it: the doorbell comes back by itself.
 */
internal fun doorbellAlerts(
    subscription: Boolean, camerasHere: Boolean, relaysOut: Boolean, relayFrom: String?, listening: DoorbellListening,
    googlesTopic: Boolean = false,
): DoorbellAlerts {
    val from = relayFrom?.ifBlank { null } ?: "another TV"
    val off = DoorbellAlerts(DoorbellAlerts.State.OFF, "Off", "Set it up in the phone app.")
    return when {
        camerasHere && subscription -> when (listening) {
            is DoorbellListening.Failing -> DoorbellAlerts(DoorbellAlerts.State.FAILING, listening.value, listening.about)
            DoorbellListening.Refused -> DoorbellAlerts(
                DoorbellAlerts.State.FAILING, "Google refused",
                "Google’s project doesn’t let this TV listen on its own; it hears the doorbell through $from instead.",
            )
            DoorbellListening.Stopped -> DoorbellAlerts(
                DoorbellAlerts.State.OFF, "Not listening", "This TV listens for the doorbell once Woodruff is running and on the network.",
            )
            else -> if (googlesTopic) {
                DoorbellAlerts(
                    DoorbellAlerts.State.FAILING, "Google’s old topic",
                    "The family listens on Google’s own topic, which Google stopped sending camera events to on 30 November 2026. Make a topic in your Google Cloud project and set it in the Device Access console.",
                )
            } else {
                DoorbellAlerts(DoorbellAlerts.State.WATCHING, "Watching", "Doorbell presses pop up on this TV, even when the other TVs are off.")
            }
        }
        // Cameras here, but the family's subscription hasn't reached this TV (a TV that relays to it
        // runs an older Woodruff): it hears the doorbell through that TV meanwhile.
        camerasHere -> if (relayFrom == null) off
            else DoorbellAlerts(DoorbellAlerts.State.THROUGH, "Through $from", "This TV hears the doorbell from $from while that TV is on.")
        // No cameras here. A TV that passes alerts on to others, and hears from none, hears nothing.
        subscription || relayFrom != null -> if (relaysOut && relayFrom == null) {
            DoorbellAlerts(DoorbellAlerts.State.OFF, "Off", "Connect the cameras on this TV to hear the doorbell.")
        } else {
            DoorbellAlerts(
                DoorbellAlerts.State.THROUGH, "Through $from",
                "This TV hears the doorbell from $from while that TV is on. Connect the cameras on this TV to hear it on its own.",
            )
        }
        else -> off
    }
}

/**
 * How long this TV has not been listening for camera alerts though it's meant to, at [now]: its cameras are signed in
 * here ([camerasHere]) and the family's alerts are set up ([subscription]), and its listener hasn't run since
 * [downSince] (null: it runs). null where it listens, or isn't meant to: a TV without the cameras hears alerts through
 * the TV linked to it, and one with no subscription has alerts off. Times are SystemClock.elapsedRealtime.
 */
internal fun notListeningFor(subscription: Boolean, camerasHere: Boolean, downSince: Long?, now: Long): Long? =
    if (subscription && camerasHere && downSince != null) (now - downSince).coerceAtLeast(0L) else null

/**
 * Since when this TV's listener hasn't run, for [notListeningFor]: from [since] at first (the start of Woodruff, when
 * nothing has started it yet) until it [started], and again from when it went [down] (stopped with the phone
 * connection, or ended by itself), counted from the first time that's said: two minutes without a break is what its
 * health waits for. While the phone connection [waits] for a network nothing can start the listener, so the time
 * starts over, and counts from when there is one: a router back after a power cut isn't a listener that stopped.
 * Times are SystemClock.elapsedRealtime. One thread at a time changes it ([Doorbell]'s lock); any reads it.
 */
internal class ListenerDown(since: Long) {
    /** null while the listener runs. */
    @Volatile var since: Long? = since
        private set

    fun started() { since = null }
    fun down(now: Long) { if (since == null) since = now }
    fun waits(now: Long) { if (since != null) since = now }
}

/** The family's person / motion choice as the TVs share it: "person=1;motion=0". */
internal fun alertsKey(person: Boolean, motion: Boolean): String = "person=${if (person) 1 else 0};motion=${if (motion) 1 else 0}"

/** [alertsKey] back into (person, motion); null for anything else. */
internal fun parseAlertsKey(value: String?): Pair<Boolean, Boolean>? {
    val parts = value?.split(';')?.mapNotNull { part -> part.split('=').takeIf { it.size == 2 }?.let { it[0].trim() to it[1].trim() } }?.toMap() ?: return null
    fun flag(name: String) = when (parts[name]) { "1" -> true; "0" -> false; else -> null }
    return (flag("person") ?: return null) to (flag("motion") ?: return null)
}

/** A TV's name as another TV sent it, fit to show ("Living Room"); null when there's none. */
internal fun cleanTvName(name: String?): String? =
    name?.filterNot { it.isISOControl() }?.trim()?.take(40)?.trim()?.ifEmpty { null }

// ---- Where a ring's camera opens ----------------------------------------------------------------

/**
 * Where a doorbell ring's camera opens on this TV (doorbell.md §2), or null for its card: nothing
 * opens without this TV's own cameras ([camerasHere]). A doorbell view on its way ([viewOpening]: a
 * screen took a ring a moment ago and the view isn't up yet) takes it first, so two doorbells ringing
 * at once switch one view rather than stack two. Woodruff's screensaver covers everything, so it
 * comes next: it wakes for the camera, given the right to open it over other apps ([canOverlay],
 * asked only then); without it, the card. Then a doorbell view already up (it switches to the
 * ringing camera), the slideshow, and Woodruff's own screens ([inApp]). The player, the photo viewer
 * and other apps get the card.
 */
internal fun pickHost(
    camerasHere: Boolean, dreaming: Boolean, canOverlay: () -> Boolean, views: Int, slideshows: Int, inApp: Boolean,
    viewOpening: Boolean = false,
): Doorbell.Host? = when {
    !camerasHere -> null
    viewOpening -> Doorbell.Host.VIEW
    dreaming -> if (canOverlay()) Doorbell.Host.SCREENSAVER else null
    views > 0 -> Doorbell.Host.VIEW
    slideshows > 0 -> Doorbell.Host.SLIDESHOW
    inApp -> Doorbell.Host.APP
    else -> null
}

/** How long a doorbell view a screen started may take to come up and still take the next ring. */
internal const val VIEW_OPENING_MS = 10_000L

/**
 * Whether a doorbell view a screen started at [startedAt] (0: none on its way) is still coming at
 * [now]: it takes the next ring ([pickHost]'s viewOpening). It usually comes up within a second; one
 * that never does (Android wouldn't start it) stops counting after [VIEW_OPENING_MS].
 */
internal fun viewOnItsWay(startedAt: Long, now: Long): Boolean = startedAt > 0 && now - startedAt in 0 until VIEW_OPENING_MS

/**
 * Which rings a screen has taken to open, so each ring opens once, on the one screen it was meant
 * for, and only while it's fresh: a screen that starts again a moment later (the slideshow, back
 * from the camera) never opens the same ring twice.
 */
internal class RingClaims(private val max: Int = 32, private val freshMs: Long = 10_000) {
    private val taken = LinkedHashSet<Long>()

    /** True once for [ring], for [host] (the screen it's meant for) at [now], while it's fresh (since it was sent: [Doorbell.Ring.sent]). */
    @Synchronized
    fun claim(ring: Doorbell.Ring, host: Doorbell.Host, now: Long): Boolean {
        if (ring.host != host || now - ring.sent > freshMs || !taken.add(ring.id)) return false
        if (taken.size > max) taken.remove(taken.first())
        return true
    }

    /** Whether a screen took the ring [id]. */
    @Synchronized
    fun taken(id: Long): Boolean = id in taken

    /** The screen that took the ring [id] couldn't open it after all: its card pops up instead. */
    @Synchronized
    fun release(id: Long) {
        taken.remove(id)
    }
}

// ---- The saved camera list ----------------------------------------------------------------------

/** The camera list as the TV keeps it (names, labels and rooms: nothing secret), as JSON. */
internal fun camerasToJson(cameras: List<Camera>): String = JSONArray().apply {
    cameras.forEach { c ->
        put(JSONObject().put("name", c.name).put("label", c.label).put("room", c.room ?: "").put("webRtc", c.webRtc).put("doorbell", c.doorbell))
    }
}.toString()

/** [camerasToJson] back into cameras; nothing for anything unreadable, and an entry without a name is skipped. */
internal fun camerasFromJson(json: String?): List<Camera> {
    val arr = runCatching { JSONArray(json ?: return emptyList()) }.getOrNull() ?: return emptyList()
    return (0 until arr.length()).mapNotNull { i ->
        val o = arr.optJSONObject(i) ?: return@mapNotNull null
        val name = o.optString("name").ifBlank { return@mapNotNull null }
        Camera(name, o.optString("label").ifBlank { "Camera" }, o.optString("room").ifBlank { null }, o.optBoolean("webRtc"), o.optBoolean("doorbell"))
    }
}
