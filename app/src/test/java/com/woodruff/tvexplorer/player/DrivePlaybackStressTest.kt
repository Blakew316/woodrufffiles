package com.woodruff.tvexplorer.player

import android.net.Uri
import android.os.Looper
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.TransferListener
import androidx.media3.datasource.cache.ContentMetadata
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.exoplayer.ExoPlayer
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.woodruff.tvexplorer.cloud.DriveApi
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.IOException
import java.time.Duration
import java.util.Collections
import kotlin.random.Random
import okhttp3.Interceptor
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody
import okhttp3.ResponseBody.Companion.asResponseBody
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import okio.Source
import okio.Timeout
import okio.buffer

/**
 * A real ExoPlayer plays a film from a stand-in Google Drive, built with what PlayerActivity builds its
 * player with: its sources ([playerSources]: subtitle files' safe sources, Media3's default sources, the TV's
 * copy of the film's start, the next film held back), the film's way to Drive ([filmsToDrive]: filmClient,
 * the token on each request, bounded pieces keeping [PLACES_KEPT] places), Media3's sources over them with
 * its retry rules ([playerMediaSources]), its load control ([playerLoading]) and renderers. Meanwhile Drive
 * and the network go wrong at random: Google busy or refusing over its limits, connections that fail to
 * open, reset mid-read or end early, places kept waiting dropped. The family seeks back and forth meanwhile.
 * Every film plays to its end, every byte the player read was the film's, every request to Drive was
 * bounded and carried the token, and what DriveAsks was told adds up.
 *
 * Google is stood in for on filmClient itself (an interceptor answers its requests as Drive would), and
 * two things are scaled to these short films: the pieces (with the films' own 8 MB, a whole one is a single
 * piece, and nothing is bounded or kept) and the windows of the TV's copy (its own 32 MB smallest film).
 *
 * The film is a sound file of noise (Media3 opens it with no decoder; on the JVM its sound races to its
 * end, which is what's wanted here: as fast as Drive gives it).
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class DrivePlaybackStressTest {
    @get:Rule val tmp = TemporaryFolder()
    private val context get() = ApplicationProvider.getApplicationContext<android.content.Context>()
    private lateinit var cache: SimpleCache
    private var player: ExoPlayer? = null

    @Before fun openCache() {
        cache = SimpleCache(tmp.newFolder("starts"), LeastRecentlyUsedCacheEvictor(8 * MB), StandaloneDatabaseProvider(context))
    }

    @After fun release() {
        player?.release()
        cache.release()
    }

    @Test fun aFilmPlaysToItsEndWithEveryByteRightWhateverDriveAndTheNetworkDo() {
        for (seed in listOf(41L, 42L, 43L, 44L)) play(seed, startAt = 0)
    }

    @Test fun aFilmContinuedPartWayPlaysToItsEndAndAgainFromTheTvsCopy() {
        // Continue watching, twice: the second time its start and end come from the TV's copy.
        for (seed in listOf(51L, 52L)) {
            play(seed, startAt = 15_000)
            play(seed, startAt = 25_000)
        }
    }

    private fun play(seed: Long, startAt: Long) {
        val rnd = Random(seed)
        val film = wav(seconds = 45, noise = Random(seed * 31))
        val id = "playback$seed"
        val key = "drive:$id"
        val drive = Drive(film, id, Random(seed * 17))
        val counts = Counts()
        val loads = PlayerLoads().apply { playing = key }
        // The player's own way to Drive, on filmClient with Google stood in for, in pieces scaled to these films.
        val client = PlayerActivity.filmClient.newBuilder().addInterceptor(drive).build()
        val toDrive = filmsToDrive(client, { TOKEN }, DrivePieces(first = 8 * KB, most = 64 * KB), counts)
        // The player's own sources over it, with a copy of the films' starts of the test's own, its windows scaled the same way.
        val sources = playerSources(context, toDrive, loads) { upstream ->
            DataSource.Factory { DriveStartsDataSource(upstream, StartWindows(64 * KB, 64 * KB, 512 * KB)) { cache } }
        }
        val checked = Checked(film, sources)
        val heapMb = context.getSystemService(android.app.ActivityManager::class.java)?.memoryClass ?: 256
        val p = ExoPlayer.Builder(context, playerRenderers(context))
            .setMediaSourceFactory(playerMediaSources(checked))
            .setLoadControl(playerLoading(heapMb, loads))
            .build()
        player = p
        val unexpected = Collections.synchronizedList(ArrayList<String>())
        var stalls = 0
        p.addListener(object : Player.Listener {
            override fun onPlayerError(error: PlaybackException) {
                // What PlayerActivity does with trouble from Drive or the network: tries again where it was.
                val http = (error.cause as? HttpDataSource.InvalidResponseCodeException)?.responseCode
                val reason = PlaybackErrors.reasonOf(error)
                if (PlaybackErrors.stallOf(http, error.errorCode, drive = true, reason) == null) {
                    unexpected += "${error.errorCodeName}: ${error.cause}\n${error.stackTraceToString().take(3_000)}"
                    return
                }
                stalls++
                android.os.Handler(Looper.getMainLooper()).postDelayed({ if (player === p) p.prepare() }, 200)
            }
        })
        p.setMediaItem(MediaItem.Builder().setMediaId(key).setUri(Uri.parse(DriveApi.mediaUrl(id))).build())
        p.seekTo(startAt)
        p.prepare()
        p.play()

        // Now and then the family seeks back or on, and Google drops the places kept waiting.
        val seeks = rnd.nextInt(2, 6)
        var seeksDone = 0
        val deadline = System.currentTimeMillis() + 50_000
        var nextSeekAt = System.currentTimeMillis() + rnd.nextLong(100, 600)
        while (p.playbackState != Player.STATE_ENDED && unexpected.isEmpty() && System.currentTimeMillis() < deadline) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(20))
            Thread.sleep(3)
            if (seeksDone < seeks && System.currentTimeMillis() >= nextSeekAt && p.duration > 0) {
                p.seekTo(rnd.nextLong(0, p.duration - 1_000))
                seeksDone++
                nextSeekAt = System.currentTimeMillis() + rnd.nextLong(100, 600)
                drive.dropSomeKept()
            }
        }
        if (unexpected.isNotEmpty()) fail("seed $seed: the player stopped over something nobody made: ${unexpected.first()}")
        assertEquals("seed $seed: played to its end (${p.playerError?.errorCodeName}, at ${p.currentPosition} of ${p.duration}, $stalls stalls)", Player.STATE_ENDED, p.playbackState)
        assertTrue("seed $seed: ended at ${p.currentPosition} of ${p.duration}", p.duration - p.currentPosition <= 500)
        p.release()
        player = null
        // The player's last load lets go of its source on its own thread, a moment after the release.
        val until = System.currentTimeMillis() + 5_000
        while (!drive.allCounted(counts) && System.currentTimeMillis() < until) idleFor(20)

        val wrong = checked.wrong.toList()
        assertTrue("seed $seed: wrong bytes: $wrong", wrong.isEmpty())
        assertEquals("seed $seed: the film's last byte was read", film.size.toLong(), checked.furthest)
        val problems = drive.problems.toList()
        assertTrue("seed $seed: Drive saw $problems", problems.isEmpty())
        assertTrue("seed $seed: something went wrong ${drive.faults} times", drive.faults > 0)
        synchronized(counts) {
            assertEquals("seed $seed: requests", drive.requests, counts.requests)
            assertEquals("seed $seed: asked", drive.asked, counts.asked)
            // What Drive sent and the player didn't read is what OkHttp had taken in and not yet handed on (less
            // than a buffer's 8 KB an answer) as an answer was let go of.
            assertTrue("seed $seed: received ${counts.received} of ${drive.delivered}", counts.received <= drive.delivered)
            assertTrue("seed $seed: received ${counts.received} of ${drive.delivered}, ${drive.answers} answers", drive.delivered - counts.received < drive.answers * 8 * KB)
        }
        // The TV's copy: the film's size as it is, and the right bytes.
        assertEquals(film.size.toLong(), ContentMetadata.getContentLength(cache.getContentMetadata(key)))
        for (span in cache.getCachedSpans(key)) {
            val data = span.file!!.readBytes()
            for (i in data.indices) if (data[i] != film[(span.position + i).toInt()]) fail("seed $seed: kept byte ${span.position + i} is wrong")
        }
    }

    private fun idleFor(ms: Long) {
        val until = System.currentTimeMillis() + ms
        while (System.currentTimeMillis() < until) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(10))
            Thread.sleep(2)
        }
    }

    /** The player's sources, with every byte the player reads of a Drive film checked against [film]. */
    private class Checked(private val film: ByteArray, private val upstream: DataSource.Factory) : DataSource.Factory {
        val wrong: MutableList<String> = Collections.synchronizedList(ArrayList())
        @Volatile var furthest = 0L

        override fun createDataSource(): DataSource = object : DataSource {
            private val inner = upstream.createDataSource()
            private var at = 0L
            private var drive = false

            override fun open(dataSpec: DataSpec): Long {
                drive = driveFileKey(dataSpec.uri) != null
                at = dataSpec.position
                return inner.open(dataSpec)
            }

            override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
                val n = inner.read(buffer, offset, length)
                if (n > 0 && drive) {
                    for (i in 0 until n) {
                        if (at + i >= film.size || buffer[offset + i] != film[(at + i).toInt()]) { wrong += "byte ${at + i}"; break }
                    }
                    at += n
                    if (at > furthest) furthest = at
                }
                return n
            }

            override fun addTransferListener(transferListener: TransferListener) = inner.addTransferListener(transferListener)
            override fun getUri(): Uri? = inner.uri
            override fun getResponseHeaders(): Map<String, List<String>> = inner.responseHeaders
            override fun close() = inner.close()
        }
    }

    private class Counts : DriveAskSink {
        var requests = 0
        var asked = 0L
        var received = 0L
        @Synchronized override fun requested(key: String?, bytes: Long) { requests++; asked += bytes }
        @Synchronized override fun received(key: String?, bytes: Long) { received += bytes }
        @Synchronized override fun refused(key: String?, http: Int, reason: String?) = Unit
    }

    /**
     * Google Drive serving [film] (the file [id]) to filmClient's requests, as it answers them (ranges, the size in
     * each Content-Range, a 416 at or past the end), going wrong now and then as [rnd] says. Its answers are read on
     * the player's loading thread and let go of on the kept places' timer at once: everything here is guarded by
     * the Drive.
     */
    private class Drive(private val film: ByteArray, private val id: String, private val rnd: Random) : Interceptor {
        val problems: MutableList<String> = Collections.synchronizedList(ArrayList())
        private val made = ArrayList<Answer>()
        var requests = 0
        var asked = 0L
        var delivered = 0L
        var faults = 0
        val answers get() = synchronized(this) { made.size }

        /** Whether [counts] has every request and every byte asked of Drive, and every answer has been let go of. */
        @Synchronized fun allCounted(counts: Counts): Boolean = synchronized(counts) {
            counts.requests == requests && counts.asked == asked && made.none { it.open }
        }

        /** Google lets go of some of the places kept waiting (and now and then the one being read). */
        @Synchronized fun dropSomeKept() {
            for (a in made) if (a.open && rnd.nextInt(3) == 0) {
                if (rnd.nextBoolean()) a.failNext = true else a.endNext = true
            }
        }

        @Synchronized private fun chance(p: Double): Boolean = rnd.nextDouble() < p

        override fun intercept(chain: Interceptor.Chain): Response {
            val request = chain.request()
            val size = film.size.toLong()
            synchronized(this) {
                if (request.url.encodedPath != "/drive/v3/files/$id" || request.url.queryParameter("alt") != "media") problems += "asked for ${request.url}"
                if (request.header("Authorization") != "Bearer $TOKEN") problems += "no token: ${request.header("Authorization")}"
                val range = RANGE.matchEntire(request.header("Range").orEmpty())
                if (range == null) problems += "asked without a range: ${request.header("Range")}"
                val at = range?.groupValues?.get(1)?.toLong() ?: 0L
                val length = range?.groupValues?.get(2)?.takeIf { it.isNotEmpty() }?.let { it.toLong() - at + 1 } ?: UNSET
                if (length == UNSET || length > 64 * KB) problems += "asked for $at+$length"
                requests++
                when {
                    chance(0.03) -> { faults++; asked += maxOf(0L, length); return refusal(request, 503, null) }
                    chance(0.01) -> { faults++; asked += maxOf(0L, length); return refusal(request, 429, null) }
                    chance(0.01) -> { faults++; asked += maxOf(0L, length); return refusal(request, 403, "userRateLimitExceeded") }
                    chance(0.02) -> { faults++; asked += maxOf(0L, length); throw IOException("connect timed out") }
                }
                if (at >= size) {
                    // Nothing there: at its very end, an empty answer to the player; past it, turned down.
                    if (at > size) asked += maxOf(0L, length)
                    return answer(request, 416, "Range Not Satisfiable", ByteArray(0).toResponseBody())
                        .newBuilder().header("Content-Range", "bytes */$size").build()
                }
                val end = if (length == UNSET) size else minOf(size, at + length)
                asked += end - at
                val body = Answer(at, end).also { made += it }
                return answer(request, 206, "Partial Content", body.buffer().asResponseBody(null, end - at)).newBuilder()
                    .header("Content-Range", "bytes $at-${end - 1}/$size").header("Content-Length", "${end - at}").build()
            }
        }

        /** An answer's body: [film] from [position] to [end], as the player reads it, going wrong as it does. */
        inner class Answer(private var position: Long, private var end: Long) : Source {
            @Volatile var open = true
            @Volatile var failNext = false
            @Volatile var endNext = false

            override fun read(sink: Buffer, byteCount: Long): Long {
                synchronized(this@Drive) {
                    if (!open) { problems += "read while closed"; throw IOException("closed") }
                    if (failNext) { failNext = false; faults++; throw IOException("Connection reset while kept") }
                    if (endNext) { endNext = false; faults++; end = position }
                    if (position >= end) return -1
                    if (chance(0.01)) { faults++; throw IOException("Connection reset") }
                    if (chance(0.005)) { faults++; end = position; return -1 }
                    val n = minOf(byteCount, end - position, 1L + rnd.nextInt(32 * 1024)).toInt()
                    sink.write(film, position.toInt(), n)
                    position += n
                    delivered += n
                    return n.toLong()
                }
            }

            override fun timeout(): Timeout = Timeout.NONE
            override fun close() { synchronized(this@Drive) { open = false } }
        }

        private fun answer(request: Request, code: Int, message: String, body: ResponseBody): Response =
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(code).message(message).body(body).build()

        private fun refusal(request: Request, code: Int, reason: String?): Response = answer(
            request, code, "Refused",
            (reason?.let { """{"error":{"errors":[{"reason":"$it"}],"code":$code}}""" } ?: "").toByteArray().toResponseBody(),
        )
    }

    private companion object {
        const val KB = 1024L
        const val MB = 1024L * 1024
        const val UNSET = C.LENGTH_UNSET.toLong()
        /** The Google token the TV's requests carry here. */
        const val TOKEN = "stand-in-token"
        /** A Range header as OkHttpDataSource writes it: from a byte, to one or to the end. */
        val RANGE = Regex("""bytes=(\d+)-(\d*)""")

        /** [seconds] of noise as an 8 kHz, 16-bit WAV file: every byte its own, so a wrong one shows. */
        fun wav(seconds: Int, noise: Random): ByteArray {
            val rate = 8_000
            val data = noise.nextBytes(rate * 2 * seconds)
            val header = java.nio.ByteBuffer.allocate(44).order(java.nio.ByteOrder.LITTLE_ENDIAN).apply {
                put("RIFF".toByteArray()); putInt(36 + data.size); put("WAVE".toByteArray())
                put("fmt ".toByteArray()); putInt(16); putShort(1); putShort(1); putInt(rate); putInt(rate * 2); putShort(2); putShort(16)
                put("data".toByteArray()); putInt(data.size)
            }.array()
            return header + data
        }
    }
}
