package com.woodruff.tvexplorer.nest

import android.content.Context
import android.util.Log
import com.woodruff.tvexplorer.tvs.TvLinks
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.atomic.AtomicBoolean

/**
 * The household's camera commands, counted together. Google lets one sign-in send ten a minute, whichever device
 * sends them, so a TV that counted only its own ([GateTimes]) filled a minute another TV had half used already.
 *
 * A TV with TVs linked to it asks each of them every 20 s, and a moment after a command goes out here
 * (POST /api/camera-commands: {"spent": {"<device>": [how many ms ago each went out]}}), telling what it knows of the
 * last minute; each answers with what it knows: its own, and what it heard. The family's Mac tells the TVs it's paired
 * with the same way. What a TV answers is passed on to the others at once, so the TVs linked to one hub hear of each
 * other through it, whether or not the hub sent anything itself. Ages, not times: the TVs' clocks differ.
 *
 * A TV with none linked to it only answers: it can't reach its hub by itself, so what it sends is heard when the hub
 * next asks, 20 s later at most, and by the hub's other TVs a moment after that. (The hub asked only while it knew of
 * a command of the last minute, its own or the Mac's: two TVs linked to an idle hub never heard of each other.)
 *
 * Nothing goes round in circles: a TV isn't told its own commands, nor what it told itself ([GateTimes.known]), an
 * answer leaves out what the asker just said, and a telling that isn't newer than what's known isn't news and isn't
 * passed on ([GateTimes.heard]).
 */
object CommandCount {
    /** After a command, before telling: a screen of tiles starting is told once. */
    private const val SETTLE_MS = 400L
    /** The linked TVs are asked this often. */
    private const val REPEAT_MS = 20_000L

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var telling: Job? = null
    private var again = false
    private var watching: Job? = null
    /** Ends the wait between two rounds: there's something to tell now ([tell]). */
    private val wake = Channel<Unit>(Channel.CONFLATED)

    /** A camera command went out here (counted by the stream's gate already): the linked TVs are told shortly. */
    internal fun spent(c: Context) = tell(c.applicationContext)

    /**
     * From now on the TVs linked to this one are asked what they sent, whether or not this TV sends anything: called
     * as the phone connection starts, and it follows the list of linked TVs (one linked later is asked too).
     */
    fun start(c: Context) {
        val app = c.applicationContext
        synchronized(this) {
            if (watching?.isActive == true) return
            watching = scope.launch {
                TvLinks.load(app)
                TvLinks.linked.collect { if (it.isNotEmpty()) tell(app) }
            }
        }
    }

    /**
     * POST /api/camera-commands ([body]) from a linked TV, this TV's hub or the family's Mac: what it knows is
     * counted here, passed on to the TVs linked to this one when it's news, and answered with what this TV knows
     * that the asker didn't just say.
     */
    fun receive(c: Context, body: JSONObject): JSONObject {
        val app = c.applicationContext
        val me = TvLinks.id(app)
        val told = fromJson(body)
        if (CameraStream.commandsTaken(me, told)) tell(app)
        return toJson(CameraStream.commandsKnown(me, has = told))
    }

    private fun tell(app: Context) {
        synchronized(this) {
            again = true
            if (telling?.isActive != true) telling = scope.launch { run(app) }
        }
        wake.trySend(Unit)
    }

    private suspend fun run(app: Context) {
        val me = TvLinks.id(app)
        while (true) {
            delay(SETTLE_MS)
            wake.tryReceive()
            synchronized(this) { again = false }
            TvLinks.load(app)
            if (!asksLinked(TvLinks.linked.value.size)) {
                // Nobody to ask or tell (a TV with none linked to it): until the next command here, or a TV is linked.
                synchronized(this) { if (!again) { telling = null; return } }
                continue
            }
            val news = runCatching { exchange(app, me) }.onFailure { Log.w("CommandCount", "couldn’t ask the linked TVs: $it") }.getOrDefault(false)
            // What a TV answered was news to this one: the others are told of it now, once it has settled. Otherwise
            // they're asked again in 20 s, or as soon as there's something to tell.
            if (!news) withTimeoutOrNull(REPEAT_MS - SETTLE_MS) { wake.receive() }
        }
    }

    /**
     * Asks every linked TV what it knows, telling each what this one does but for that TV's own commands and what
     * it said itself, and counts what each answers. Whether any answer was news.
     */
    private suspend fun exchange(app: Context, me: String): Boolean {
        val news = AtomicBoolean(false)
        TvLinks.forEachLinked(app) { tv ->
            val body = toJson(CameraStream.commandsKnown(me, to = tv.id)).toString()
            if (CameraStream.commandsTaken(me, fromJson(JSONObject(TvLinks.cameraCommands(tv, body))), via = tv.id)) news.set(true)
        }
        return news.get()
    }

    /** {"spent": {"<device>": [ages in ms]}}. */
    internal fun toJson(known: Map<String, List<Long>>): JSONObject =
        JSONObject().put("spent", JSONObject().apply { known.forEach { (who, ages) -> put(who, JSONArray(ages)) } })

    /** [toJson] back: each device's ages; anything that isn't one is left out. */
    internal fun fromJson(body: JSONObject): Map<String, List<Long>> {
        val spent = body.optJSONObject("spent") ?: return emptyMap()
        val all = LinkedHashMap<String, List<Long>>()
        for (who in spent.keys()) {
            val arr = spent.optJSONArray(who) ?: continue
            val name = who.trim().take(80)
            if (name.isEmpty() || all.size >= 16) continue
            all[name] = (0 until minOf(arr.length(), 40)).mapNotNull { i -> arr.optLong(i, -1L).takeIf { it >= 0 } }
        }
        return all
    }
}

/**
 * Whether a TV asks the TVs linked to it what camera commands they sent: whenever it has any ([linked] of them), with
 * or without a command of its own to tell. They can't reach it by themselves, so unasked, nobody hears what they sent.
 */
internal fun asksLinked(linked: Int): Boolean = linked > 0
