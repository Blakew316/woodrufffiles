package com.woodruff.tvexplorer.player

import android.net.Uri
import android.os.Looper
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSourceException
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.TransferListener
import androidx.media3.datasource.cache.ContentMetadata
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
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

/**
 * A real ExoPlayer plays a film from a stand-in Google Drive through the player's own Drive sources,
 * built as PlayerActivity builds them (subtitle files' safe sources, Media3's default sources, the TV's
 * copy of the film's start, the next film held back, bounded pieces keeping four places, its retry
 * rules), while Drive and the network go wrong at random: Google busy or refusing over its limits,
 * connections that fail to open, reset mid-read or end early, places kept waiting dropped. The family
 * seeks back and forth meanwhile. Every film plays to its end, every byte the player read was the film's,
 * every request to Drive was bounded, and what DriveAsks was told adds up.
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
        val drive = Drive(film, Random(seed * 17))
        val id = "playback$seed"
        val key = "drive:$id"
        val counts = Counts()
        val loads = PlayerLoads().apply { playing = key }
        val bounded = DataSource.Factory {
            BoundedDriveSource(drive.connection(), DrivePieces(first = 8 * KB, most = 64 * KB), counts, more = drive::connection, placesKept = 4)
        }
        val starts = DataSource.Factory {
            DriveStartsDataSource(HeldDriveSource.factory(bounded, loads), StartWindows(64 * KB, 64 * KB, 512 * KB)) { cache }
        }
        val checked = Checked(film, SidecarLoading.dataSourceFactory(DefaultDataSource.Factory(context, starts)))
        val p = ExoPlayer.Builder(context)
            .setMediaSourceFactory(DefaultMediaSourceFactory(checked).setLoadErrorHandlingPolicy(FilmStartsErrorPolicy()))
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
            assertEquals("seed $seed: received", drive.delivered, counts.received)
            assertEquals("seed $seed: asked", drive.asked, counts.asked)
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
     * Google Drive serving [film] as OkHttpDataSource sees it (ranges, the size in each Content-Range, a
     * 416 past the end), going wrong now and then as [rnd] says. Used from the player's loading thread and
     * the kept places' timer at once: everything here is guarded by the Drive.
     */
    private class Drive(private val film: ByteArray, private val rnd: Random) {
        val problems: MutableList<String> = Collections.synchronizedList(ArrayList())
        private val made = ArrayList<Connection>()
        var requests = 0
        var asked = 0L
        var delivered = 0L
        var faults = 0

        @Synchronized fun connection(): DataSource = Connection().also { made += it }

        /** Whether [counts] has everything asked of Drive and sent so far. */
        @Synchronized fun allCounted(counts: Counts): Boolean = synchronized(counts) {
            counts.requests == requests && counts.received == delivered && counts.asked == asked
        }

        /** Google lets go of some of the places kept waiting (and now and then the one being read). */
        @Synchronized fun dropSomeKept() {
            for (c in made) if (c.isOpen && rnd.nextInt(3) == 0) {
                if (rnd.nextBoolean()) c.failNext = true else c.endNext = true
            }
        }

        @Synchronized private fun chance(p: Double): Boolean = rnd.nextDouble() < p

        inner class Connection : DataSource {
            @Volatile private var spec: DataSpec? = null
            @Volatile var failNext = false
            @Volatile var endNext = false
            private var position = 0L
            private var end = 0L
            private var headers: Map<String, List<String>> = emptyMap()
            val isOpen get() = spec != null

            override fun open(dataSpec: DataSpec): Long {
                val size = film.size.toLong()
                val at = dataSpec.position
                val length = dataSpec.length
                synchronized(this@Drive) {
                    if (spec != null) problems += "opened again while open"
                    if (length == UNSET || length > 64 * KB) problems += "asked for $at+$length"
                    requests++
                    when {
                        chance(0.03) -> { faults++; asked += maxOf(0L, length); throw refusal(503, null, dataSpec) }
                        chance(0.01) -> { faults++; asked += maxOf(0L, length); throw refusal(429, null, dataSpec) }
                        chance(0.01) -> { faults++; asked += maxOf(0L, length); throw refusal(403, "userRateLimitExceeded", dataSpec) }
                        chance(0.02) -> { faults++; asked += maxOf(0L, length); throw IOException("connect timed out") }
                    }
                    if (at > size) {
                        asked += maxOf(0L, length)
                        throw HttpDataSource.InvalidResponseCodeException(
                            416, null, DataSourceException(PlaybackException.ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE),
                            mapOf("Content-Range" to listOf("bytes */$size")), dataSpec, ByteArray(0),
                        )
                    }
                    position = at
                    end = if (length == UNSET) size else minOf(size, at + length)
                    headers = if (at == size) mapOf("Content-Range" to listOf("bytes */$size"))
                    else mapOf("Content-Range" to listOf("bytes $at-${end - 1}/$size"), "Content-Length" to listOf("${end - at}"))
                    asked += end - at
                    spec = dataSpec
                }
                return if (length != UNSET) length else end - at
            }

            override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
                if (length == 0) return 0
                synchronized(this@Drive) {
                    if (spec == null) { problems += "read while closed"; throw IOException("closed") }
                    if (failNext) { failNext = false; faults++; throw IOException("Connection reset while kept") }
                    if (endNext) { endNext = false; faults++; end = position }
                    if (position >= end) return C.RESULT_END_OF_INPUT
                    if (chance(0.01)) { faults++; throw IOException("Connection reset") }
                    if (chance(0.005)) { faults++; end = position; return C.RESULT_END_OF_INPUT }
                    val n = minOf(length.toLong(), end - position, 1L + rnd.nextInt(32 * 1024)).toInt()
                    System.arraycopy(film, position.toInt(), buffer, offset, n)
                    position += n
                    delivered += n
                    return n
                }
            }

            override fun getUri(): Uri? = spec?.uri
            override fun getResponseHeaders(): Map<String, List<String>> = if (spec == null) emptyMap() else headers
            override fun close() { spec = null }
            override fun addTransferListener(transferListener: TransferListener) = Unit
        }

        private fun refusal(code: Int, reason: String?, spec: DataSpec) = HttpDataSource.InvalidResponseCodeException(
            code, null, null, emptyMap(), spec,
            reason?.let { """{"error":{"errors":[{"reason":"$it"}],"code":$code}}""".toByteArray() } ?: ByteArray(0),
        )
    }

    private companion object {
        const val KB = 1024L
        const val MB = 1024L * 1024
        const val UNSET = C.LENGTH_UNSET.toLong()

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
