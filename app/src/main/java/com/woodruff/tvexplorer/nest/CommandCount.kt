package com.woodruff.tvexplorer.nest

import android.content.Context
import android.util.Log
import com.woodruff.tvexplorer.tvs.TvLinks
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.atomic.AtomicBoolean

/**
 * The household's camera commands, counted together. Google lets one sign-in send ten a minute, whichever device
 * sends them, so a TV that counted only its own ([GateTimes]) filled a minute another TV had half used already.
 *
 * A TV with TVs linked to it tells each what it knows of the last minute a moment after a command goes out here
 * (POST /api/camera-commands: {"spent": {"<device>": [how many ms ago each went out]}}), and each answers with what it
 * knows: its own, and what it heard. The family's Mac tells the TVs it's paired with the same way. What's new is
 * passed on, so the TVs linked to one hub hear of each other through it, and it's asked again every 20 s while any
 * command of the last minute is known. Ages, not times: the TVs' clocks differ.
 *
 * A TV with none linked to it only answers: it can't reach its hub by itself, so what it sends is heard when the hub
 * next tells it something. Two such TVs busy while their hub sends nothing don't hear of each other.
 */
object CommandCount {
    /** After a command, before telling: a screen of tiles starting is told once. */
    private const val SETTLE_MS = 400L
    /** Asked again this often while a command of the last minute is known. */
    private const val REPEAT_MS = 20_000L

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var telling: Job? = null
    private var again = false

    /** A camera command went out here (counted by the stream's gate already): the linked TVs are told shortly. */
    internal fun spent(c: Context) = tell(c.applicationContext)

    /**
     * POST /api/camera-commands ([body]) from a linked TV, this TV's hub or the family's Mac: what it knows is
     * counted here, passed on to the TVs linked to this one when it's news, and answered with what this TV knows.
     */
    fun receive(c: Context, body: JSONObject): JSONObject {
        val app = c.applicationContext
        val me = TvLinks.id(app)
        if (take(body, me)) tell(app)
        return toJson(CameraStream.commandsKnown(me))
    }

    private fun tell(app: Context) {
        synchronized(this) {
            again = true
            if (telling?.isActive == true) return
            telling = scope.launch { run(app) }
        }
    }

    private suspend fun run(app: Context) {
        val me = TvLinks.id(app)
        delay(SETTLE_MS)
        while (true) {
            synchronized(this) { again = false }
            TvLinks.load(app)
            // Nobody to tell (a TV with none linked to it), or nothing left to say: until the next command here.
            val quiet = TvLinks.linked.value.isEmpty() || CameraStream.commandsKnown(me).isEmpty()
            if (quiet) synchronized(this) { if (!again) { telling = null; return } }
            if (quiet) continue
            val news = runCatching { exchange(app, me) }.onFailure { Log.w("CommandCount", "couldn’t tell the linked TVs: $it") }.getOrDefault(false)
            // What a TV answered was news to this one: the others are told of it too, once it has settled.
            var waited = if (news) REPEAT_MS - SETTLE_MS else 0L
            while (waited < REPEAT_MS && !synchronized(this) { again }) { delay(SETTLE_MS); waited += SETTLE_MS }
        }
    }

    /** Tells every linked TV what this one knows, and counts what each answers. Whether any answer was news. */
    private suspend fun exchange(app: Context, me: String): Boolean {
        val body = toJson(CameraStream.commandsKnown(me)).toString()
        val news = AtomicBoolean(false)
        TvLinks.forEachLinked(app) { tv -> if (take(JSONObject(TvLinks.cameraCommands(tv, body)), me)) news.set(true) }
        return news.get()
    }

    /** Counts what [body] says each device sent, but for this TV's own ([me]). Whether any of it was news. */
    private fun take(body: JSONObject, me: String): Boolean {
        var news = false
        for ((who, ages) in fromJson(body)) if (who != me && CameraStream.commandsHeard(who, ages)) news = true
        return news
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
