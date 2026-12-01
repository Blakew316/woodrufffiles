package com.woodruff.tvexplorer.player

import android.os.SystemClock
import androidx.media3.common.C
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.LoadEventInfo
import androidx.media3.exoplayer.source.MediaLoadData
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.CancellableContinuation
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Delay
import kotlinx.coroutines.DisposableHandle
import kotlinx.coroutines.InternalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.util.PriorityQueue
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.resume
import kotlin.random.Random

/**
 * The player's ways of getting over trouble, under thousands of random sequences of errors and
 * events, each checked against what they say they do: the one try at once ([RetryAtOnce], its token
 * dropped off the main thread while the family presses Play or Back), the wait for the next try
 * ([RetryWait], the network coming and going, stops and new stalls), how each error is taken
 * ([PlaybackErrors]: which ones are waited out, how long, how often a film is tried where it was), and
 * a film paused by a sound output that left ([NoisyPause], outputs coming and going as the seconds are
 * looked at). Time is a virtual clock: every sequence runs the same way every time.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class PlayerRetryStressTest {
    private val base by lazy { ExoPlayer.Builder(ApplicationProvider.getApplicationContext()).build() }

    @After fun release() {
        base.release()
    }

    // ---- RetryWait ---------------------------------------------------------------------------

    @Test fun theNextTryComesOnceAtTheRightMomentWhateverTheNetworkDoes() {
        val seeds = Random(7_001)
        repeat(3_000) { n ->
            val seed = seeds.nextLong()
            val rnd = Random(seed)
            val time = VirtualTime()
            val scope = CoroutineScope(SupervisorJob() + time)
            val comebacks = MutableStateFlow(rnd.nextInt(0, 3))
            val tries = ArrayList<Long>()
            val wait = RetryWait(scope, comebacks, delayMs = PlaybackErrors.RETRY_MS) { tries += time.now }

            // What it says it does: one try per arm, at the end of the wait or at the first comeback since
            // the last try (or, with none yet, since it was armed) if it follows the network; none once stopped.
            class Armed(val at: Long, val wait: Long, val follow: Boolean, val mark: Int)
            var armed: Armed? = null
            var beforeTry: Int? = null
            val expected = ArrayList<Long>()
            val log = ArrayList<String>()
            fun tried(at: Long) { expected += at; beforeTry = comebacks.value; armed = null }

            repeat(rnd.nextInt(5, 40)) {
                val until = time.now + when (rnd.nextInt(4)) { 0 -> 0L; 1 -> rnd.nextLong(0, 2_000); else -> rnd.nextLong(0, 400_000) }
                armed?.let { a -> if (a.at + a.wait <= until) tried(a.at + a.wait) }
                time.advanceTo(until)
                when (rnd.nextInt(10)) {
                    0, 1, 2, 3 -> {
                        val follow = rnd.nextInt(4) != 0
                        val w = listOf(PlaybackErrors.RETRY_MS, PlaybackErrors.LIMIT_RETRY_MS, rnd.nextLong(1, 300_000)).random(rnd)
                        log += "${time.now}: arm $w follow=$follow"
                        wait.arm(w, followNetwork = follow)
                        val mark = beforeTry ?: comebacks.value
                        armed = Armed(time.now, w, follow, mark)
                        if (follow && comebacks.value != mark) tried(time.now)
                    }
                    4, 5, 6 -> {
                        log += "${time.now}: the network is back"
                        comebacks.value++
                        armed?.let { a -> if (a.follow && comebacks.value != a.mark) tried(time.now) }
                    }
                    7 -> {
                        log += "${time.now}: stop"
                        wait.stop()
                        armed = null
                        beforeTry = null
                    }
                    else -> Unit
                }
                time.runCurrent()
                if (tries != expected) fail("sequence $n (seed $seed): tried at $tries, expected $expected\n${log.joinToString("\n")}")
                if (wait.waiting != (armed != null)) fail("sequence $n (seed $seed): waiting ${wait.waiting}, expected ${armed != null}\n${log.joinToString("\n")}")
            }
            scope.cancel()
        }
    }

    // ---- RetryAtOnce -------------------------------------------------------------------------

    @Test fun eachFilmHasOneTryAtOnceEachWayUntilItPlaysAndItsNewTokenOnlyOnceTheOldOneIsDropped() {
        val seeds = Random(7_002)
        repeat(2_000) { n ->
            val seed = seeds.nextLong()
            val rnd = Random(seed)
            val main = VirtualTime()
            val io = VirtualTime()
            val scope = CoroutineScope(SupervisorJob() + main)
            val p = Counting(base)
            var current: Player? = p
            var dropping = 0 // tokens being dropped right now
            var dropped = 0
            val retry = RetryAtOnce(scope, current = { current }, io = io) { dropping--; dropped++ }
            val log = ArrayList<String>()
            fun problem(what: String): Nothing = fail("sequence $n (seed $seed): $what\n${log.joinToString("\n")}") as Nothing

            // What it says it does, per film since it last played: one try as it was, one with a new token.
            var asItWas: String? = null
            var newToken: String? = null
            var renewals = 0
            val films = listOf("drive:a", "drive:b", "drive:c", "/storage/USB/film.mkv")

            repeat(rnd.nextInt(5, 60)) {
                when (rnd.nextInt(12)) {
                    in 0..5 -> {
                        // The film fails, as Drive or the network has it.
                        val key = if (rnd.nextInt(4) == 0) films.random(rnd) else films.first()
                        val drive = key.startsWith("drive:")
                        val (http, reason) = TROUBLE.random(rnd)
                        p.state = Player.STATE_IDLE
                        val kind = PlaybackErrors.stallOf(http, if (http == null) PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED else PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS, drive, reason)
                        if (kind == null) { log += "$key: $http $reason, not a stall"; return@repeat }
                        val limit = http == 429 || PlaybackErrors.isDailyLimit(reason) || PlaybackErrors.isRateLimit(reason)
                        val token = PlaybackErrors.tokenRefused(http, reason)
                        val way = when {
                            !drive || limit -> null
                            token -> if (newToken == key) null else RetryAtOnce.Way.NEW_TOKEN
                            else -> if (asItWas == key) null else RetryAtOnce.Way.AS_IT_WAS
                        }
                        val before = p.prepares
                        val went = retry.tryAgain(p, key, http, drive, reason)
                        log += "$key: $http $reason -> ${if (went) way else "wait"}"
                        if (went != (way != null)) problem("tried at once: $went, expected $way")
                        when (way) {
                            RetryAtOnce.Way.AS_IT_WAS -> { asItWas = key; if (p.prepares != before + 1) problem("not started again at once") }
                            RetryAtOnce.Way.NEW_TOKEN -> { newToken = key; dropping++; renewals++; if (p.prepares != before) problem("started again before its token was dropped") }
                            null -> {
                                if (p.prepares != before) problem("started again without a try")
                                // Drive turning the film down for good only after its try with a new token.
                                if (PlaybackErrors.refusedForGood(http, drive, reason, retry.hadNewToken(key)) && newToken != key) problem("given up on with no new token tried")
                            }
                        }
                        if (retry.hadTry(key) != (key == asItWas || key == newToken)) problem("hadTry(${key}) is ${retry.hadTry(key)}")
                        if (retry.hadNewToken(key) != (key == newToken)) problem("hadNewToken(${key}) is ${retry.hadNewToken(key)}")
                    }
                    6 -> { log += "it plays"; retry.played(); asItWas = null; newToken = null; p.state = Player.STATE_READY }
                    7 -> { log += "Play pressed"; p.prepare() }
                    8 -> { log += "let go"; current = null }
                    9 -> { log += "a new start"; current = p }
                    else -> {
                        // The token is dropped (off the main thread), and the try goes ahead if it still should.
                        val state = p.playbackState
                        val before = p.prepares
                        val waiting = dropping
                        settle(main, io)
                        log += "tokens dropped ($waiting)"
                        if (dropping != 0) problem("$dropping tokens still being dropped")
                        val started = p.prepares - before
                        val should = if (waiting > 0 && current === p && state == Player.STATE_IDLE) 1 else 0
                        if (started != should && !(waiting > 1 && started == 1 && should == 1)) problem("started $started times once its token was dropped, expected $should")
                    }
                }
            }
            settle(main, io)
            if (dropped != renewals) problem("dropped $dropped tokens for $renewals tries with a new one")
            scope.cancel()
        }
    }

    // ---- PlaybackErrors ----------------------------------------------------------------------

    @Test fun everyErrorIsTakenTheWayItSaysWhateverItIs() {
        val rnd = Random(7_003)
        val codes = PLAYBACK_CODES
        repeat(20_000) {
            val http: Int? = if (rnd.nextInt(3) == 0) null else listOf(200, 206, 400, 401, 403, 404, 410, 416, 429, 500, 502, 503, 504, 599, 600).random(rnd)
            val reason = listOf(null, "", "downloadQuotaExceeded", "DOWNLOADQUOTAEXCEEDED", "userRateLimitExceeded", "rateLimitExceeded", "forbidden", "authError", "notFound").random(rnd)
            val code = codes.random(rnd)
            val drive = rnd.nextBoolean()
            val hadTry = rnd.nextBoolean()
            val what = "http=$http reason=$reason code=$code drive=$drive"
            val stall = PlaybackErrors.stallOf(http, code, drive, reason)

            // Waited out only what passes: Drive's refusals (never a link's), busy or failing servers, no connection.
            if (stall != null) {
                if (http in setOf(401, 403)) assertTrue(what, drive)
                if (http == null) assertEquals(what, Stall.NETWORK, stall)
                if (http != null && http !in setOf(401, 403, 429) && http !in 500..599) fail("$what waited out as $stall")
                assertTrue(what, !stall.stopped)
                // A growing wait, never shorter than 10 s nor longer than 5 minutes.
                var last = 0L
                for (tries in 0..10) {
                    val wait = PlaybackErrors.retryWaitMs(stall, tries)
                    assertTrue("$what: wait $wait", wait in PlaybackErrors.RETRY_MS..PlaybackErrors.LIMIT_RETRY_MS)
                    assertTrue("$what: waits shrink", wait >= last)
                    last = wait
                }
            } else {
                if (http == 429 || (http != null && http in 500..599)) fail("$what not waited out")
                if (drive && http in setOf(401, 403)) fail("$what not waited out")
            }
            if (drive && http == 403 && PlaybackErrors.isDailyLimit(reason)) assertEquals(what, Stall.LIMIT, stall)
            // Turned down for good only after its new token: a 403 of Drive's that isn't one of its limits.
            if (PlaybackErrors.refusedForGood(http, drive, reason, hadTry)) {
                assertTrue(what, hadTry && drive && http == 403)
                assertEquals(what, Stall.REFUSED, stall)
                assertTrue(what, PlaybackErrors.tokenRefused(http, reason))
            }
            // A token worth renewing: a 401, or a 403 that isn't one of Google's limits.
            if (PlaybackErrors.tokenRefused(http, reason)) assertTrue(what, http == 401 || (http == 403 && !PlaybackErrors.isDailyLimit(reason) && !PlaybackErrors.isRateLimit(reason)))
            // Media3 never asks again by itself what a second asking can't change.
            val policy = FilmStartsErrorPolicy()
            if (http != null) {
                val e = HttpDataSource.InvalidResponseCodeException(http, null, null, emptyMap(), DataSpec(android.net.Uri.EMPTY), ByteArray(0))
                val info = LoadErrorHandlingPolicy.LoadErrorInfo(LoadEventInfo(1, DataSpec(android.net.Uri.EMPTY), SystemClock.elapsedRealtime()), MediaLoadData(C.DATA_TYPE_MEDIA), e, 1)
                val again = policy.getRetryDelayMsFor(info)
                if (PlaybackErrors.noRetryFor(http)) assertEquals(what, C.TIME_UNSET, again)
            }
            // Said in plain words, whatever it was.
            val why = PlaybackErrors.why(code, http, drive, rnd.nextBoolean())
            assertTrue(what, why.isNotBlank() && !why.contains("ERROR_CODE"))
            // Tried where it was a few times at most, a film that has played here more often than one that never has.
            val tries = PlaybackErrors.triesInPlace(code, played = false)
            val playedTries = PlaybackErrors.triesInPlace(code, played = true)
            assertTrue(what, tries in 0..PlaybackErrors.IN_PLACE_WAITS_MS.size && playedTries in tries..PlaybackErrors.IN_PLACE_WAITS_MS.size)
            assertTrue(what, playedTries >= PlaybackErrors.IN_PLACE_WAITS_MS.size - 1)
        }
        // Each try in place has its wait, all together under half a minute (a soundbar coming back).
        assertTrue(PlaybackErrors.IN_PLACE_WAITS_MS.sum() < 30_000)
        assertEquals(PlaybackErrors.IN_PLACE_WAITS_MS.sorted(), PlaybackErrors.IN_PLACE_WAITS_MS)
    }

    // ---- NoisyPause --------------------------------------------------------------------------

    @Test fun aFilmPausedByAnOutputThatLeftPlaysOnlyWhenItsBackInTimeAndNobodyTookOver() {
        val seeds = Random(7_004)
        val kinds = listOf(2, 8, 9, 10, 22, 26) // speaker, Bluetooth, HDMI, HDMI ARC, USB headset, Bluetooth LE
        repeat(5_000) { n ->
            val rnd = Random(seeds.nextLong())
            val before = kinds.filter { rnd.nextInt(3) == 0 }.toSet()
            val pause = NoisyPause.Paused(at = 100_000, usedAt = 0, outputs = before, item = "drive:a")
            // What's connected as the seconds go: what left comes back (or doesn't), others come and go.
            var now = before.filter { rnd.nextBoolean() }.toSet()
            var takenOver = false
            var since = rnd.nextLong(0, 1_000) // the first look comes within a second
            var done: NoisyPause.Step? = null
            var completeInTime = false
            while (done == null) {
                if (rnd.nextInt(4) == 0) now = kinds.filter { (it in before && rnd.nextInt(3) != 0) || rnd.nextInt(5) == 0 }.toSet()
                if (rnd.nextInt(40) == 0) takenOver = true
                val step = NoisyPause.step(pause, now, since, takenOver)
                val what = "sequence $n: at $since ms, before $before, now $now, taken over $takenOver: $step"
                when (step) {
                    NoisyPause.Step.PLAY -> {
                        assertTrue(what, !takenOver && before.isNotEmpty() && now.containsAll(before) && since >= NoisyPause.SETTLE_MS)
                        // Back in time: by the look just after the window at the latest.
                        assertTrue(what, since <= NoisyPause.WITHIN_MS + LOOK_MS)
                        done = step
                    }
                    NoisyPause.Step.LEAVE -> {
                        assertTrue(what, takenOver || before.isEmpty() || since > NoisyPause.WITHIN_MS)
                        done = step
                    }
                    NoisyPause.Step.WAIT -> {
                        assertTrue(what, !takenOver)
                        // Nothing left waiting once it's all back after the first moments.
                        assertTrue(what, since < NoisyPause.SETTLE_MS || !now.containsAll(before))
                        assertTrue(what, since <= NoisyPause.WITHIN_MS)
                    }
                }
                if (since in NoisyPause.SETTLE_MS..NoisyPause.WITHIN_MS && now.containsAll(before)) completeInTime = true
                since += LOOK_MS + rnd.nextLong(-50, 51) // a look each second, give or take
            }
            if (completeInTime && done != NoisyPause.Step.PLAY && !takenOver && before.isNotEmpty()) fail("sequence $n: back in time, never played")
        }
        // Only a film that was playing is one Android stopped.
        for (was in listOf(true, false)) for (pwr in listOf(true, false)) for (noisy in listOf(true, false)) {
            assertEquals(was && !pwr && noisy, NoisyPause.stopped(was, pwr, noisy))
        }
    }

    // ---- How it's run ------------------------------------------------------------------------

    /** Runs the main thread and the background one in turn until neither has anything due. */
    private fun settle(main: VirtualTime, io: VirtualTime) {
        while (main.due() || io.due()) {
            main.runCurrent()
            io.runCurrent()
        }
    }

    /** A player never started, under one that only counts how often it's started, in the state the test sets. */
    private class Counting(base: Player) : ForwardingPlayer(base) {
        var prepares = 0
        var state = Player.STATE_IDLE

        override fun prepare() {
            prepares++
            state = Player.STATE_BUFFERING
        }

        override fun getPlaybackState(): Int = state
    }

    /**
     * Coroutines on a clock of the test's own: what's due runs when the test moves the clock on
     * ([advanceTo]) or lets what's due now run ([runCurrent]), in the order it was asked for.
     */
    @OptIn(InternalCoroutinesApi::class)
    private class VirtualTime : CoroutineDispatcher(), Delay {
        var now = 0L
            private set
        private var order = 0L
        private class Task(val at: Long, val order: Long, val block: Runnable) { var cancelled = false }
        private val tasks = PriorityQueue<Task>(compareBy<Task>({ it.at }, { it.order }))

        override fun dispatch(context: CoroutineContext, block: Runnable) {
            tasks += Task(now, order++, block)
        }

        override fun scheduleResumeAfterDelay(timeMillis: Long, continuation: CancellableContinuation<Unit>) {
            val task = Task(now + timeMillis.coerceAtLeast(0), order++, Runnable { continuation.resume(Unit) })
            tasks += task
            continuation.invokeOnCancellation { task.cancelled = true }
        }

        override fun invokeOnTimeout(timeMillis: Long, block: Runnable, context: CoroutineContext): DisposableHandle {
            val task = Task(now + timeMillis.coerceAtLeast(0), order++, block)
            tasks += task
            return DisposableHandle { task.cancelled = true }
        }

        fun runCurrent() = advanceTo(now)

        fun due(): Boolean = tasks.any { !it.cancelled && it.at <= now }

        fun advanceTo(time: Long) {
            while (true) {
                val next = tasks.peek() ?: break
                if (next.at > time) break
                tasks.poll()
                now = maxOf(now, next.at)
                if (!next.cancelled) next.block.run()
            }
            now = maxOf(now, time)
        }
    }

    private companion object {
        /** How often PlayerActivity looks at a pause of Android's ([NoisyPause]). */
        const val LOOK_MS = 1_000L

        /** Trouble from Drive or the network: the answer (null: none came) and Google's reason. */
        val TROUBLE: List<Pair<Int?, String?>> = listOf(
            null to null, null to null, 503 to null, 500 to null, 429 to null, 401 to null, 401 to "authError",
            403 to null, 403 to "forbidden", 403 to "downloadQuotaExceeded", 403 to "userRateLimitExceeded", 403 to "rateLimitExceeded",
        )

        val PLAYBACK_CODES = listOf(
            PlaybackException.ERROR_CODE_UNSPECIFIED, PlaybackException.ERROR_CODE_REMOTE_ERROR, PlaybackException.ERROR_CODE_TIMEOUT,
            PlaybackException.ERROR_CODE_FAILED_RUNTIME_CHECK, PlaybackException.ERROR_CODE_IO_UNSPECIFIED,
            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED, PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT,
            PlaybackException.ERROR_CODE_IO_INVALID_HTTP_CONTENT_TYPE, PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS,
            PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND, PlaybackException.ERROR_CODE_IO_NO_PERMISSION,
            PlaybackException.ERROR_CODE_IO_CLEARTEXT_NOT_PERMITTED, PlaybackException.ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE,
            PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED, PlaybackException.ERROR_CODE_PARSING_MANIFEST_MALFORMED,
            PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED, PlaybackException.ERROR_CODE_PARSING_MANIFEST_UNSUPPORTED,
            PlaybackException.ERROR_CODE_DECODER_INIT_FAILED, PlaybackException.ERROR_CODE_DECODER_QUERY_FAILED,
            PlaybackException.ERROR_CODE_DECODING_FAILED, PlaybackException.ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES,
            PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED, PlaybackException.ERROR_CODE_AUDIO_TRACK_INIT_FAILED,
            PlaybackException.ERROR_CODE_AUDIO_TRACK_WRITE_FAILED, PlaybackException.ERROR_CODE_DRM_UNSPECIFIED,
        )
    }
}
