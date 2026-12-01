package com.woodruff.tvexplorer.player

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSourceException
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.TransferListener
import androidx.media3.datasource.cache.CacheSpan
import androidx.media3.datasource.cache.ContentMetadata
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.woodruff.tvexplorer.cloud.DriveApi
import org.junit.After
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.io.IOException
import java.io.InterruptedIOException
import java.util.Collections
import java.util.IdentityHashMap
import kotlin.random.Random

/**
 * The whole way a Drive film is read, as the player reads it, under thousands of random loads and
 * faults: the TV's copy of the film's start (DriveStartsDataSource, its size check and WindowSink) over
 * HeldDriveSource over BoundedDriveSource keeping places (four) over a stand-in Drive that answers
 * ranges the way Drive and OkHttpDataSource do.
 *
 * The loads are the player's: straight plays from anywhere, Mp4Extractor-style hops between two to four
 * places, seeks back and forward, bounded and unbounded requests, reads of every size, a new player now
 * and then, another reader holding part of the TV's copy, and the next film held back for a moment. The
 * faults are Drive's and the network's: refusals (403 over its limits or not, 401, 404, 429, 5xx), a
 * connection that fails to open, resets mid-read or ends cleanly early, a kept place dropped while it
 * waits, the load interrupted. A load that fails is opened again from where it got, as Media3's loader
 * does.
 *
 * Checked throughout: every byte the player gets is the film's, in place; a read never ends before the
 * end of what was asked or of the film; every request to Drive is bounded, within the load that made it
 * and no bigger than the largest piece; a connection is never opened twice or read once closed; every
 * connection is closed or kept, and no more kept than allowed; what DriveAsks is told adds up to what
 * Drive was asked and sent; the errors the player sees are the very ones Drive or the network made; the
 * TV's copy holds only the film's first and last bytes, and the right ones, and the film's size as it is.
 * Every scenario has its own seed, said with any failure.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class DriveChainStressTest {
    @get:Rule val tmp = TemporaryFolder()

    private val pieces = DrivePieces(first = 8 * KB, most = 64 * KB)
    private val windows = StartWindows(headBytes = 64 * KB, tailBytes = 64 * KB, minFileBytes = 512 * KB)
    /** The bytes every scenario's film is cut from (each at its own offset, so no two films are alike). */
    private val bytes = Random(20_261_201).nextBytes(4 * MB.toInt())
    private lateinit var cache: SimpleCache
    /** What the scenarios went through, counted: each test checks it saw what it's there to stress. */
    private val seen = java.util.concurrent.ConcurrentHashMap<String, Int>()

    @Before fun openCache() {
        // Small enough that older films' starts make way as the scenarios go on (Media3's own eviction).
        cache = SimpleCache(tmp.newFolder("starts"), LeastRecentlyUsedCacheEvictor(3 * MB), StandaloneDatabaseProvider(ApplicationProvider.getApplicationContext()))
    }

    @After fun releaseCache() {
        cache.release()
    }

    @Test fun everyByteIsRightThroughTheTvsCopyWhateverDriveDoes() {
        val seeds = Random(1_201)
        repeat(SCENARIOS) { Scenario(seeds.nextLong(), cached = true).run() }
        saw(KEPT_READ, TIMER_CLOSED, ENDED_EARLY, "Injected", "InterruptedIOException", "403", "429", "503", SMALL_REQUEST)
    }

    @Test fun everyByteIsRightStraightFromDriveWhateverDriveDoes() {
        // No copy on the TV (it couldn't be opened, or the film isn't kept): the same chain without it,
        // and now and then a Drive that doesn't say the file's size.
        val seeds = Random(2_202)
        repeat(SCENARIOS) { Scenario(seeds.nextLong(), cached = false).run() }
        saw(KEPT_READ, TIMER_CLOSED, ENDED_EARLY, "Injected", "InterruptedIOException", "401", "403", "429", "500", SMALL_REQUEST)
    }

    @Test fun keptPlacesAreLetGoOfOnTime() {
        // Places kept for a few hundredths of a second on the real clock: whatever the timer lets go of
        // while the player reads, nothing is read once closed, and in the end every connection is closed.
        val seeds = Random(3_303)
        repeat(SCENARIOS / 6) { Scenario(seeds.nextLong(), cached = true, realTime = true).run() }
        saw(KEPT_READ, TIMER_CLOSED, "Injected")
    }

    @Test fun twoReadersOfOneFilmShareTheTvsCopy() {
        // The player and the scrub preview read the same film at once, each its own way to Drive, through
        // the one copy of its start on the TV: each its own bytes right, the copy's too, its size as it is.
        val seeds = Random(4_404)
        repeat(SCENARIOS / 6) {
            val a = Scenario(seeds.nextLong(), cached = true)
            val b = Scenario(seeds.nextLong(), cached = true, film = Film(a.id, a.size, a.base))
            val failures: MutableList<Throwable> = Collections.synchronizedList(ArrayList())
            val readers = listOf(a, b).map { s -> Thread { try { s.run() } catch (t: Throwable) { failures += t } } }
            readers.forEach { it.start() }
            readers.forEach { it.join(120_000) }
            if (readers.any { it.isAlive }) fail("scenarios ${a.seed} and ${b.seed} never finished")
            failures.firstOrNull()?.let { throw it }
            a.checkCopy()
        }
        saw(KEPT_READ, "Injected")
    }

    private fun saw(vararg what: String) {
        for (w in what) if ((seen[w] ?: 0) == 0) fail("the scenarios never had $w: $seen")
    }

    private fun count(what: String) {
        seen.merge(what, 1, Int::plus)
    }

    // ---- A scenario: one film, one player (now and then a new one), many loads ------------------

    /** A film two scenarios read at once. */
    private class Film(val id: String, val size: Long, val base: Int)

    private inner class Scenario(val seed: Long, val cached: Boolean, val realTime: Boolean = false, film: Film? = null) {
        val rnd = Random(seed)
        val id = film?.id ?: ("s" + java.lang.Long.toString(seed and Long.MAX_VALUE, 36))
        val uri: Uri = Uri.parse(DriveApi.mediaUrl(id))
        val key = "drive:$id"
        val size: Long = when (rnd.nextInt(10)) {
            0 -> rnd.nextLong(1, 64 * KB) // a clip: smaller than one window
            1, 2 -> rnd.nextLong(64 * KB, 512 * KB) // under the size whose start is kept
            else -> rnd.nextLong(512 * KB, 1_536 * KB)
        }.let { film?.size ?: it }
        val base = rnd.nextInt(bytes.size - size.toInt() + 1).let { film?.base ?: it }
        val saysSize = cached || rnd.nextInt(4) != 0
        val faults = Faults(rnd, saysSize)
        val drive = Drive(this)
        val counts = Counts()
        val placesKept = listOf(4, 4, 4, 4, 1, 2, PLACES_KEPT).random(rnd)
        val skip = listOf(2 * KB, 4 * KB, 16 * KB, SKIP_AT_MOST).random(rnd)
        val keptFor = if (realTime) rnd.nextLong(10, 120) else KEPT_FOR_MS
        /** The clock kept places are timed by: the player's time, moved on as it reads and waits. */
        var now = 0L
        val loads = PlayerLoads().apply { playing = key }
        /** How many more looks a held load waits; whether it's let go instead. */
        var heldLooks = 0
        var heldLetGo = false
        val chains = ArrayList<Chain>()
        lateinit var chain: Chain
        /** Parts of the TV's copy held by another reader (the scrub preview), as Media3 locks them. */
        val locked = ArrayList<CacheSpan>()
        val log = ArrayDeque<String>()
        var loadsDone = 0

        /** One player's way to the film, and every connection to Drive it made. */
        inner class Chain(val n: Int) {
            val made: MutableList<Drive.Connection> = Collections.synchronizedList(ArrayList())
            val bounded = DataSource.Factory {
                BoundedDriveSource(
                    drive.connection(made), pieces, counts, more = { drive.connection(made) }, placesKept = placesKept,
                    skipAtMost = skip, keptForMs = keptFor, clock = { if (realTime) System.nanoTime() / 1_000_000 else now },
                )
            }
            val held = DataSource.Factory {
                HeldDriveSource(bounded.createDataSource(), loads) {
                    when {
                        Thread.currentThread().isInterrupted -> false
                        // Done on Up next: the player lets go of the load (its next one is the film's own).
                        heldLetGo -> { loads.playing = key; false }
                        else -> { if (--heldLooks <= 0) loads.playing = key; true }
                    }
                }
            }
            val source: DataSource = DriveStartsDataSource(held, windows) { if (cached) cache else null }
            fun open() = synchronized(made) { made.count { it.isOpen } }
        }

        fun note(line: String) {
            log.addLast(line)
            if (log.size > 40) log.removeFirst()
        }

        fun problem(what: String): Nothing =
            throw AssertionError("Scenario $seed (cached=$cached, size=$size, saysSize=$saysSize, places=$placesKept, skip=$skip, $faults), after $loadsDone loads: $what\nLast steps:\n" + log.joinToString("\n"))

        fun newChain() {
            chain = Chain(chains.size).also { chains += it }
            note("new player ${chain.n}")
        }

        fun run() {
            newChain()
            val steps = rnd.nextInt(20, 60)
            repeat(steps) { step() }
            // Another reader's hold on the TV's copy ends; the timers' work is done.
            locked.forEach { cache.releaseHoleSpan(it) }
            locked.clear()
            chains.forEach { settle(it) }
            checkDrive()
            checkCopy()
            // Started again with nothing going wrong: every byte right, and nothing kept that's wrong.
            drive.faultsOn = false
            newChain()
            load(0, UNSET, minOf(size, 80 * KB))
            load(maxOf(0, size - 50 * KB), UNSET, Long.MAX_VALUE)
            val spot = rnd.nextLong(0, size + 1)
            load(spot, UNSET, 100 * KB)
            chains.forEach { settle(it) }
            checkDrive()
            checkCopy()
            if (realTime) chains.forEach { allClosed(it) }
            drive.forget()
        }

        fun step() {
            now += rnd.nextLong(0, 300)
            when (rnd.nextInt(100)) {
                in 0..21 -> load(position(), UNSET, amount())
                in 22..46 -> hop()
                in 47..61 -> bounded()
                in 62..68 -> {
                    // A seek back, then on.
                    val to = maxOf(0L, position() - rnd.nextLong(0, 200 * KB))
                    load(to, UNSET, amount())
                }
                in 69..71 -> newChain()
                in 72..78 -> lockOrUnlock()
                in 79..86 -> dropKept()
                in 87..90 -> { now += rnd.nextLong(KEPT_FOR_MS / 2, 2 * KEPT_FOR_MS); note("waited until $now") }
                in 91..95 -> {
                    // The next film's load, held until it plays (or let go of meanwhile).
                    loads.playing = "drive:another"
                    heldLooks = rnd.nextInt(1, 5)
                    heldLetGo = rnd.nextInt(5) == 0
                    note("held for $heldLooks looks, let go: $heldLetGo")
                    load(position(), UNSET, amount())
                    loads.playing = key
                    heldLetGo = false
                }
                in 96..97 -> if (realTime) Thread.sleep(rnd.nextLong(0, keptFor * 2))
                else -> pastTheEnd()
            }
        }

        /** Mp4Extractor reading tracks that lie apart: a little at each place in turn, each a little further on each time. */
        fun hop() {
            val places = LongArray(rnd.nextInt(2, 5)) { position() }
            val rounds = rnd.nextInt(3, 16)
            // Now and then each load names its end (another reader's, or the TV's copy asking for what's
            // between its kept pieces): a place kept may go on past it, and the load still ends there.
            val bounded = rnd.nextInt(4) == 0
            note("hop between ${places.toList()} for $rounds rounds${if (bounded) ", each load bounded" else ""}")
            repeat(rounds) {
                for (i in places.indices) {
                    if (places[i] >= size) continue
                    val length = if (bounded) minOf(size - places[i], rnd.nextLong(pieces.first + 1, 6 * pieces.first)) else UNSET
                    val got = load(places[i], length, if (bounded && rnd.nextInt(3) == 0) Long.MAX_VALUE else rnd.nextLong(1, 8 * KB))
                    places[i] = when (rnd.nextInt(20)) {
                        0 -> maxOf(0L, got - rnd.nextLong(0, 20 * KB)) // back a little (a seek within the track)
                        1 -> got + rnd.nextLong(skip, 4 * skip) // further than a kept place reaches
                        else -> got + rnd.nextLong(0, skip + 1) // the bytes between its samples
                    }
                }
                now += rnd.nextLong(0, 50)
            }
        }

        /** A request that names its end: the TV's copy filling a gap, a subtitle file, Media3's own bounded loads. */
        fun bounded() {
            val at = rnd.nextLong(0, size)
            val length = minOf(size - at, if (rnd.nextInt(3) == 0) rnd.nextLong(1, pieces.first + 1) else rnd.nextLong(1, 300 * KB))
            val want = if (rnd.nextInt(3) == 0) rnd.nextLong(0, length + 1) else Long.MAX_VALUE
            load(at, length, want)
        }

        /** Another reader of the TV's copy (the scrub preview) holds part of it, or lets go. */
        fun lockOrUnlock() {
            if (!cached) return
            if (locked.isNotEmpty() && rnd.nextBoolean()) {
                val span = locked.removeAt(rnd.nextInt(locked.size))
                cache.releaseHoleSpan(span)
                note("let go of ${span.position}+${span.length}")
                return
            }
            val at = position().coerceAtMost(maxOf(0, size - 1))
            val span = cache.startReadWriteNonBlocking(key, at, rnd.nextLong(1, 300 * KB)) ?: return
            if (!span.isCached) { locked += span; note("another reader holds ${span.position}+${span.length}") }
        }

        /** Google lets go of places kept waiting (between loads, the connections still open): their next read fails, or ends. */
        fun dropKept() {
            val all = synchronized(chain.made) { chain.made.filter { it.isOpen } }
            for (c in all) {
                if (rnd.nextDouble() >= faults.dropKept) continue
                if (rnd.nextBoolean()) c.failNext = Injected(DROPPED_KEPT) else c.endNext = true
            }
            note("dropped some of ${all.size} connections")
        }

        /** A load past the film's end (a damaged index): an error, nothing else. */
        fun pastTheEnd() {
            val at = size + rnd.nextLong(1, 100 * KB)
            note("past the end at $at")
            attempt(at, UNSET, 1_000, pastEnd = true)
        }

        fun position(): Long = when (rnd.nextInt(20)) {
            0, 1, 2 -> 0L
            3, 4, 5 -> rnd.nextLong(0, minOf(size, 70 * KB) + 1)
            6, 7, 8 -> maxOf(0L, size - rnd.nextLong(0, 70 * KB))
            9 -> maxOf(0L, size - rnd.nextLong(0, 3 * KB))
            10 -> size
            else -> rnd.nextLong(0, size + 1)
        }

        fun amount(): Long = when (rnd.nextInt(10)) {
            0, 1, 2 -> rnd.nextLong(1, 16 * KB)
            3, 4, 5 -> rnd.nextLong(16 * KB, 200 * KB)
            6, 7 -> rnd.nextLong(200 * KB, MB)
            else -> Long.MAX_VALUE
        }

        /**
         * A load from [position], [length] asked ([UNSET]: to the end), of [want] bytes or to its end:
         * opened again from where it got after each failure, as Media3's loader does. Where it got to.
         */
        fun load(position: Long, length: Long, want: Long): Long {
            var at = position
            var left = want
            var tries = 0
            while (true) {
                val asked = if (length == UNSET) UNSET else length - (at - position)
                if (asked == 0L) return at
                val r = attempt(at, asked, left)
                at = r.first
                left -= r.second
                if (r.third == null || left <= 0) return at
                // Media3 counts the failures in a row that brought nothing.
                tries = if (r.second > 0) 0 else tries + 1
                if (tries > 40) problem("a load from $at failed $tries times running with nothing read: ${r.third}")
            }
        }

        /** One open, reads, close. Where it got to, what it read, and the error that ended it (null: none). */
        fun attempt(position: Long, length: Long, want: Long, pastEnd: Boolean = false): Triple<Long, Long, IOException?> {
            loadsDone++
            drive.window(position, length)
            note("load ${chain.n}: $position+${if (length == UNSET) "" else "$length"} want ${if (want == Long.MAX_VALUE) "all" else "$want"}")
            val spec = DataSpec.Builder().setUri(uri).setPosition(position).setLength(length).setFlags(PLAYER).build()
            var at = position
            var read = 0L
            var error: IOException? = null
            val source = chain.source
            try {
                if (drive.faultsOn && rnd.nextDouble() < faults.interrupt) Thread.currentThread().interrupt()
                val opened = source.open(spec)
                if (pastEnd) problem("opened past the end ($opened)")
                val expected = when {
                    length != UNSET -> length
                    else -> size - position
                }
                if (opened != expected && !(opened == UNSET && !saysSize)) problem("open said $opened, expected $expected")
                val end = if (length == UNSET) size else position + length
                while (read < want) {
                    if (drive.faultsOn && rnd.nextDouble() < faults.interrupt) Thread.currentThread().interrupt()
                    val n = readOnce(source, minOf(want - read, readSize()), at)
                    if (n == C.RESULT_END_OF_INPUT) {
                        if (at != end) problem("the read ended at $at, short of $end")
                        break
                    }
                    at += n
                    read += n
                    if (at > end) problem("read to $at, past the end of what was asked ($end)")
                }
            } catch (e: IOException) {
                error = e
                expected(e, pastEnd)
            } finally {
                // Media3's loader closes its source whatever happened (now and then twice), its
                // thread's interrupt still set; the thread is cleared for its next load.
                source.close()
                if (rnd.nextInt(10) == 0) source.close()
                Thread.interrupted()
            }
            if (pastEnd && error == null) problem("a load past the end didn't fail")
            if (!drive.faultsOn && error != null) problem("with nothing going wrong, a load failed: $error")
            note("  got to $at (${read} read)${error?.let { " failed: $it" } ?: ""}")
            settle(chain)
            checkCounts()
            return Triple(at, read, error)
        }

        /** One read of [length] bytes from [at] into a buffer with guards around it: whatever it says it read is the film's, and nothing else was touched. */
        fun readOnce(source: DataSource, length: Long, at: Long): Int {
            val len = length.toInt()
            val offset = rnd.nextInt(0, 64)
            val buffer = ByteArray(offset + len + 64) { GUARD }
            val n = source.read(buffer, offset, len)
            if (n == C.RESULT_END_OF_INPUT) {
                if ((0 until buffer.size).any { buffer[it] != GUARD }) problem("END_OF_INPUT, but the buffer was written to")
                return n
            }
            if (n <= 0 || n > len) problem("a read of $len returned $n")
            for (i in 0 until n) if (buffer[offset + i] != byteAt(at + i)) problem("byte ${at + i} is wrong (read of $n from $at)")
            for (i in 0 until offset) if (buffer[i] != GUARD) problem("a read wrote before its offset")
            for (i in offset + n until buffer.size) if (buffer[i] != GUARD) problem("a read wrote past what it said it read")
            return n
        }

        fun readSize(): Long = when (rnd.nextInt(10)) {
            0 -> rnd.nextLong(1, 16)
            1, 2 -> rnd.nextLong(16, 4 * KB)
            3, 4, 5 -> rnd.nextLong(4 * KB, 20 * KB)
            else -> rnd.nextLong(20 * KB, 70 * KB)
        }

        /** An error the player may see: one Drive or the network made (the very one), a held load let go, or the film's end for a load past it. */
        fun expected(e: IOException, pastEnd: Boolean) {
            if (e is StaleStartException) problem("the film was taken for replaced: $e")
            if (pastEnd) {
                val code = (e as? HttpDataSource.InvalidResponseCodeException)?.responseCode
                val outOfRange = (e as? DataSourceException)?.reason == PlaybackException.ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE
                if (code == 416 || outOfRange || e in drive.injected) return
                problem("a load past the end failed with $e")
            }
            if ((e as? DataSourceException)?.reason == PlaybackException.ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE) problem("read 'past the end' within the film: $e")
            if ((e as? HttpDataSource.InvalidResponseCodeException)?.responseCode == 416) problem("Drive was asked past the film's end: $e")
            count((e as? HttpDataSource.InvalidResponseCodeException)?.responseCode?.toString() ?: e.javaClass.simpleName)
            if (e.message == DROPPED_KEPT) problem("a kept place Google let go of failed the load instead of being asked for afresh")
            if (e in drive.injected) return
            // An answer that ended early (Drive said more was coming): a dropped connection, tried again.
            if (e is HttpDataSource.HttpDataSourceException && e !is HttpDataSource.InvalidResponseCodeException &&
                e.reason == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED && drive.endedEarly > 0
            ) return count(ENDED_EARLY)
            if (e is InterruptedIOException && (heldLetGo || e.message == "The player let go of this load")) return
            problem("an error nobody made: $e\n${e.stackTraceToString()}")
        }

        /** The player's connections settle: a place made way for is let go of on the timer's thread, at once. */
        fun settle(c: Chain) {
            val until = System.currentTimeMillis() + 3_000
            while (c.open() > placesKept && System.currentTimeMillis() < until) Thread.sleep(1)
            if (c.open() > placesKept) problem("player ${c.n} has ${c.open()} connections open, more than the $placesKept places it keeps")
        }

        fun allClosed(c: Chain) {
            val until = System.currentTimeMillis() + 5_000
            while (c.open() > 0 && System.currentTimeMillis() < until) Thread.sleep(2)
            if (c.open() > 0) problem("player ${c.n} still has ${c.open()} connections open long after their time")
        }

        /** What DriveAsks was told is what Drive was asked and sent. */
        fun checkCounts() {
            synchronized(counts) {
                if (counts.requests != drive.requests.size) problem("${counts.requests} requests counted, Drive had ${drive.requests.size}")
                val asked = drive.requests.sumOf { it.second }
                if (counts.asked != asked) problem("${counts.asked} bytes counted as asked, Drive was asked for $asked")
                if (counts.received != drive.delivered) problem("${counts.received} bytes counted as received, Drive sent ${drive.delivered}")
                if (counts.refusals != drive.quotaRefusals) problem("${counts.refusals} refusals counted, Drive refused over its limits ${drive.quotaRefusals} times")
                if (counts.keys.any { it != key }) problem("counted under ${counts.keys}")
            }
        }

        fun checkDrive() {
            if (drive.problems.isNotEmpty()) problem("Drive saw: " + drive.problems.take(5).joinToString("; "))
            checkCounts()
        }

        /** The TV's copy: only the film's first and last bytes, the right ones, and its size as it is. */
        fun checkCopy() {
            if (!cached) return
            val length = ContentMetadata.getContentLength(cache.getContentMetadata(key))
            if (length != UNSET && length != size) problem("the TV's copy says the film is $length bytes; it's $size")
            val kept = windows.of(size)
            for (span in cache.getCachedSpans(key)) {
                if (kept.none { span.position >= it.first && span.position + span.length <= it.last + 1 }) problem("kept ${span.position}+${span.length}, outside the film's start and end")
                val file = span.file ?: problem("a kept span with no file")
                val data = file.readBytes()
                if (data.size.toLong() != span.length) problem("kept span ${span.position}+${span.length} has ${data.size} bytes")
                for (i in data.indices) if (data[i] != byteAt(span.position + i)) problem("kept byte ${span.position + i} is wrong")
            }
        }

        fun byteAt(at: Long): Byte = bytes[base + at.toInt()]
    }

    // ---- Drive, and what goes wrong with it ---------------------------------------------------

    private class Injected(message: String) : IOException(message)

    /** How often each thing goes wrong in a scenario (some scenarios have none of one kind). */
    private class Faults(rnd: Random, saysSize: Boolean) {
        val refuse = listOf(0.0, 0.0, 0.01, 0.03, 0.08).random(rnd)
        val openFails = listOf(0.0, 0.01, 0.03).random(rnd)
        val reset = listOf(0.0, 0.005, 0.02, 0.05).random(rnd)
        /** A connection that ends cleanly short of its answer's end (where Drive says the size: otherwise it reads as the film's end). */
        val cleanEnd = if (saysSize) listOf(0.0, 0.005, 0.02).random(rnd) else 0.0
        /** A clean end may come before an answer's first byte. */
        val emptyAnswers = rnd.nextBoolean()
        val dropKept = listOf(0.0, 0.2, 0.5).random(rnd)
        val interrupt = listOf(0.0, 0.0, 0.005).random(rnd)
        /** Reads give fewer bytes than asked, as a network does. */
        val partial = rnd.nextBoolean()

        override fun toString() = "refuse=$refuse openFails=$openFails reset=$reset cleanEnd=$cleanEnd emptyAnswers=$emptyAnswers dropKept=$dropKept interrupt=$interrupt partial=$partial"
    }

    /**
     * Google Drive serving the scenario's film as OkHttpDataSource sees it: each request a range (the
     * Content-Range says the file's size, unless the scenario's Drive doesn't), whose length OkHttp
     * reports as asked even past the file's end; from the very end, nothing (Drive's 416 with the size,
     * which OkHttp takes as nothing to read); past it, the 416 itself. Records every request (and what it
     * asked for, as far as the file goes when Drive said), every byte sent, and anything done that
     * shouldn't be.
     */
    private inner class Drive(private val s: Scenario) {
        /** Each request made, and the bytes it asked for as DriveAsks should count them. Test thread only. */
        val requests = ArrayList<Pair<DataSpec, Long>>()
        val problems: MutableList<String> = Collections.synchronizedList(ArrayList())
        val injected: MutableSet<Throwable> = Collections.newSetFromMap(IdentityHashMap())
        var delivered = 0L
        var quotaRefusals = 0
        /** Answers that ended cleanly short of their end. */
        var endedEarly = 0
        var faultsOn = true
        private var from = 0L
        private var to = UNSET
        private var requestsThisLoad = 0
        var load = 0
        private var ids = 0

        fun connection(owner: MutableList<Connection>): DataSource = Connection(ids++).also { owner += it }

        /** The load under way: every request it makes must lie within it. */
        fun window(position: Long, length: Long) {
            load++
            from = position
            to = if (length == UNSET) UNSET else position + length
            requestsThisLoad = 0
        }

        fun forget() {
            requests.clear()
            injected.clear()
        }

        inner class Connection(val id: Int) : DataSource {
            @Volatile var spec: DataSpec? = null
            @Volatile var failNext: IOException? = null
            @Volatile var endNext = false
            private var start = 0L
            private var openedIn = -1
            private var position = 0L
            private var end = 0L
            private var headers: Map<String, List<String>> = emptyMap()
            val isOpen get() = spec != null

            override fun open(dataSpec: DataSpec): Long {
                if (++requestsThisLoad > 5_000) throw AssertionError("runaway: $requestsThisLoad requests in one load")
                if (spec != null) problems += "connection $id opened again while open"
                val at = dataSpec.position
                val length = dataSpec.length
                if (length == UNSET) problems += "an unbounded request from $at"
                else if (length > pieces.most) problems += "a request of $length bytes, more than the largest piece"
                if (at < from || (to != UNSET && length != UNSET && at + length > to)) problems += "asked $at+$length outside the load $from..$to"
                if (driveFileKey(dataSpec.uri) != s.key) problems += "asked for ${dataSpec.uri}"
                if (Thread.currentThread().isInterrupted) fail(dataSpec, InterruptedIOException("interrupted"))
                if (faultsOn && s.rnd.nextDouble() < s.faults.refuse) refuse(dataSpec)
                if (faultsOn && s.rnd.nextDouble() < s.faults.openFails) fail(dataSpec, Injected("connect timed out"))
                val size = s.size
                if (at > size) {
                    val e = HttpDataSource.InvalidResponseCodeException(
                        416, "Range Not Satisfiable", DataSourceException(PlaybackException.ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE),
                        mapOf("Content-Range" to listOf("bytes */$size")), dataSpec, ByteArray(0),
                    )
                    fail(dataSpec, e)
                }
                start = at
                position = at
                if (at == size) {
                    end = size
                    headers = mapOf("Content-Range" to listOf("bytes */$size"))
                    requests += dataSpec to 0L
                    spec = dataSpec
                    return if (length != UNSET) length else 0
                }
                end = if (length == UNSET) size else minOf(size, at + length)
                headers = mapOf(
                    "Content-Range" to listOf("bytes $at-${end - 1}/${if (s.saysSize) "$size" else "*"}"),
                    "Content-Length" to listOf("${end - at}"),
                )
                requests += dataSpec to if (s.saysSize || length == UNSET) end - at else length
                if (length < pieces.first) count(SMALL_REQUEST)
                openedIn = load
                spec = dataSpec
                return when {
                    length != UNSET -> length
                    s.saysSize -> end - at
                    else -> UNSET
                }
            }

            private fun fail(dataSpec: DataSpec, e: IOException): Nothing {
                requests += dataSpec to maxOf(0L, dataSpec.length)
                injected += e
                throw e
            }

            private fun refuse(dataSpec: DataSpec): Nothing {
                val (code, reason) = REFUSALS.random(s.rnd)
                val body = reason?.let { """{"error":{"errors":[{"domain":"usageLimits","reason":"$it","message":"No."}],"code":$code}}""".toByteArray() } ?: ByteArray(0)
                if (code == 429 || (code == 403 && reason in QUOTA_REASONS)) quotaRefusals++
                fail(dataSpec, HttpDataSource.InvalidResponseCodeException(code, "Refused", null, emptyMap(), dataSpec, body))
            }

            override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
                if (length == 0) return 0
                if (spec == null) {
                    problems += "connection $id read while closed"
                    throw IOException("closed")
                }
                if (Thread.currentThread().isInterrupted) throw InterruptedIOException("interrupted").also { injected += it }
                failNext?.let { failNext = null; injected += it; throw it }
                if (endNext) { endNext = false; if (position < end) endedEarly++; end = position }
                if (position >= end) return C.RESULT_END_OF_INPUT
                if (faultsOn && s.rnd.nextDouble() < s.faults.reset) throw Injected("Connection reset").also { injected += it }
                if (faultsOn && s.rnd.nextDouble() < s.faults.cleanEnd && (s.faults.emptyAnswers || position > start)) {
                    endedEarly++
                    end = position
                    return C.RESULT_END_OF_INPUT
                }
                if (openedIn != load) count(KEPT_READ)
                var n = minOf(length.toLong(), end - position).toInt()
                if (s.faults.partial && n > 1) n = 1 + s.rnd.nextInt(n)
                System.arraycopy(bytes, s.base + position.toInt(), buffer, offset, n)
                position += n
                delivered += n
                return n
            }

            override fun getUri(): Uri? = spec?.uri
            override fun getResponseHeaders(): Map<String, List<String>> = if (spec == null) emptyMap() else headers
            override fun close() {
                if (spec != null && Thread.currentThread().name == "drive-kept-places") count(TIMER_CLOSED)
                spec = null
            }
            override fun addTransferListener(transferListener: TransferListener) = Unit
        }
    }

    private class Counts : DriveAskSink {
        var requests = 0
        var asked = 0L
        var received = 0L
        var refusals = 0
        val keys = HashSet<String?>()
        @Synchronized override fun requested(key: String?, bytes: Long) { requests++; asked += bytes; keys += key }
        @Synchronized override fun received(key: String?, bytes: Long) { received += bytes; if (bytes > 0) keys += key }
        @Synchronized override fun refused(key: String?, http: Int, reason: String?) { refusals++; keys += key }
    }

    private companion object {
        const val KEPT_READ = "a read of a place kept from an earlier load"
        const val TIMER_CLOSED = "a place let go of on the timer's thread"
        const val ENDED_EARLY = "an answer that ended early"
        const val SMALL_REQUEST = "a request smaller than a piece"
        const val KB = 1024L
        const val MB = 1024L * 1024
        const val UNSET = C.LENGTH_UNSET.toLong()
        const val GUARD: Byte = 0x5A
        const val DROPPED_KEPT = "Connection reset while kept"
        const val SCENARIOS = 240
        /** As the player's loads are flagged. */
        const val PLAYER = DataSpec.FLAG_DONT_CACHE_IF_LENGTH_UNKNOWN or DataSpec.FLAG_ALLOW_CACHE_FRAGMENTATION
        val QUOTA_REASONS = setOf("downloadQuotaExceeded", "userRateLimitExceeded", "rateLimitExceeded")
        val REFUSALS: List<Pair<Int, String?>> = listOf(
            403 to "downloadQuotaExceeded", 403 to "userRateLimitExceeded", 403 to "rateLimitExceeded", 403 to "forbidden", 403 to null,
            401 to null, 404 to "notFound", 429 to null, 500 to null, 503 to "backendError",
        )
    }
}
