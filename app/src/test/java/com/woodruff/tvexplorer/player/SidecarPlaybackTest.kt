package com.woodruff.tvexplorer.player

import android.net.Uri
import android.os.Looper
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.TransferListener
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File
import java.time.Duration

/**
 * A subtitle file beside a film, attached as the player attaches it (marked, through the safe
 * sources and parsers), reaches Media3 as a subtitle track with its language and flags, after the
 * film's own; and one that's gone never stops the film. A real ExoPlayer over a small sound file.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class SidecarPlaybackTest {
    @get:Rule val tmp = TemporaryFolder()
    private val context get() = ApplicationProvider.getApplicationContext<android.content.Context>()
    private var player: ExoPlayer? = null

    private var readAgain: SidecarLoading.ReadAgain? = null

    @After fun release() {
        player?.release()
        readAgain?.stop()
    }

    @Test fun aSidecarBecomesASubtitleTrackWithItsLanguage() {
        val dir = tmp.newFolder("Films")
        val film = wav(File(dir, "Heat.wav"))
        val srt = File(dir, "Heat.es.sdh.srt").apply { writeBytes("1\n00:00:00,100 --> 00:00:00,900\nSeñor\n\n".toByteArray(charset("windows-1252"))) }
        // As its name reads beside a film (a sound file stands in for the film: nothing to decode).
        val name = Sidecars.pairNames(listOf("Heat.mkv"), listOf(srt.name), ownFolder = false).single().single().name
        val sidecars = listOf(Sidecar(Uri.fromFile(srt).toString(), "application/x-subrip", name.language, name.forced, name.sdh))

        val p = prepared(film, sidecars)

        assertNull(p.playerError)
        val text = SubtitleTracks.of(p.currentTracks)
        assertEquals(1, text.size)
        assertEquals("es", text.single().track.language)
        assertTrue(text.single().track.sdh)
        assertEquals(listOf("Spanish (SDH)"), SubtitleTracks.labels(text.map { it.track }, java.util.Locale.US))
    }

    @Test fun aWindowsEncodedSidecarShowsItsAccents() {
        val dir = tmp.newFolder("Films")
        // The cue lasts most of the film: it shows however late its file is read in on a busy machine (a
        // second's film with a cue in it ended now and then before the cue came).
        val film = wav(File(dir, "Heat.wav"), seconds = 10)
        val srt = File(dir, "Heat.es.srt").apply { writeBytes("1\n00:00:00,100 --> 00:00:09,500\nSeñor, ¿qué tal?\n\n".toByteArray(charset("windows-1252"))) }
        val p = prepared(film, listOf(Sidecar(Uri.fromFile(srt).toString(), "application/x-subrip", "es")))
        val shown = ArrayList<String>()
        p.addListener(object : Player.Listener {
            override fun onCues(cueGroup: androidx.media3.common.text.CueGroup) { cueGroup.cues.forEach { shown += it.text.toString() } }
        })
        // Its subtitles on, and the film's own clock (no sound to keep time by on the JVM).
        p.trackSelectionParameters = p.trackSelectionParameters.buildUpon()
            .setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, true)
            .setPreferredTextLanguage("es")
            .build()
        p.play()
        val deadline = System.currentTimeMillis() + 10_000
        while (shown.isEmpty() && System.currentTimeMillis() < deadline) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(20))
            Thread.sleep(5)
        }
        assertEquals("Señor, ¿qué tal?", shown.firstOrNull())
    }

    @Test fun aSidecarThatsGoneLeavesTheFilmPlaying() {
        val dir = tmp.newFolder("Films")
        val film = wav(File(dir, "Heat.wav"))
        val gone = Sidecar(Uri.fromFile(File(dir, "Heat.en.srt")).toString(), "application/x-subrip", "en")

        val p = prepared(film, listOf(gone))

        // No "Can't play": the film is ready, with an empty English track where the file was.
        assertNull(p.playerError)
        assertEquals(Player.STATE_READY, p.playbackState)
    }

    @Test fun aSidecarWhoseFirstRequestFailsStillShowsItsSubtitles() {
        val dir = tmp.newFolder("Films")
        // The cue lasts most of the film: it shows however late its file is read in.
        val film = wav(File(dir, "Heat.wav"), seconds = 10)
        val srt = File(dir, "Heat.es.srt").apply { writeBytes("1\n00:00:00,100 --> 00:00:09,500\nSeñor\n\n".toByteArray()) }
        // A moment's network trouble as the film starts: the subtitle file's first request fails.
        val sources = SidecarLoading.dataSourceFactory(FirstSubtitleRequestFails(DefaultDataSource.Factory(context))) { pauseFor(it / 100) }
        // Its subtitles on from the start: switched on only once it's ready, Media3 can trip over its own
        // cancelled first load of them (a race of its own, not this one's).
        val p = prepared(film, listOf(Sidecar(Uri.fromFile(srt).toString(), "application/x-subrip", "es")), sources, subtitles = "es")
        val shown = ArrayList<String>()
        p.addListener(object : Player.Listener {
            override fun onCues(cueGroup: androidx.media3.common.text.CueGroup) { cueGroup.cues.forEach { shown += it.text.toString() } }
        })
        // The film's own clock (no sound to keep time by on the JVM).
        p.trackSelectionParameters = p.trackSelectionParameters.buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, true).build()
        p.play()
        val deadline = System.currentTimeMillis() + 10_000
        while (shown.isEmpty() && System.currentTimeMillis() < deadline) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(20))
            Thread.sleep(5)
        }
        // Tried again, and read in full: not an empty track for the whole film.
        assertEquals("Señor", shown.firstOrNull())
    }

    @Test fun aSidecarThatFailsAWhileAsTheFilmStartsShowsOnceItReadsWithoutASeek() {
        val dir = tmp.newFolder("Films")
        // A minute of CD-quality sound: how far it's loaded shows whether the film's own loading was held back.
        val film = wav(File(dir, "Heat.wav"), seconds = 60, rate = 48_000, channels = 2)
        val srt = File(dir, "Heat.es.srt").apply { writeBytes("1\n00:00:00,100 --> 00:00:59,500\nSeñor\n\n".toByteArray()) }
        // Google busy a little longer as the film starts: the subtitle file's request and its one more try at once fail.
        val upstream = SubtitleRequestsFail(DefaultDataSource.Factory(context), failures = 2)
        // Wired as PlayerActivity wires them: let go of and read again off the film's loading, taken again once it reads.
        val showAgain = SidecarLoading.ShowAgain()
        val main = android.os.Handler(Looper.getMainLooper())
        var buffered = -1L
        val again = SidecarLoading.ReadAgain(
            away = { uri -> main.post { player?.let { p -> showAgain.away(p, uri) { p.trackSelectionParameters = it } } } },
            back = { uri ->
                main.post {
                    val p = player ?: return@post
                    buffered = p.bufferedPosition
                    showAgain.back(p, uri) { p.trackSelectionParameters = it }
                }
            },
            waits = longArrayOf(2_000),
        ).also { readAgain = it }
        val sidecar = Sidecar(Uri.fromFile(srt).toString(), "application/x-subrip", "es")
        val sources = SidecarLoading.dataSourceFactory(upstream, again) { pauseFor(it) }
        val p = prepared(film, listOf(sidecar), sources, subtitles = "es") { showAgain.tracks(it, it.currentTracks) { params -> it.trackSelectionParameters = params } }
        val shown = ArrayList<String>()
        var seeks = 0
        p.addListener(object : Player.Listener {
            override fun onCues(cueGroup: androidx.media3.common.text.CueGroup) { cueGroup.cues.forEach { shown += it.text.toString() } }
            override fun onPositionDiscontinuity(oldPosition: Player.PositionInfo, newPosition: Player.PositionInfo, reason: Int) {
                if (reason == Player.DISCONTINUITY_REASON_SEEK) seeks++
            }
        })
        // Paused at its start (as a film put back after an update): the file comes back, and its track is taken again.
        waitFor("the subtitle file read again and its track taken again") {
            buffered >= 0 && SubtitleTracks.of(p.currentTracks).any { it.track.selected }
        }
        // Meanwhile the film loaded on as if nothing were wrong (a shown subtitle file still loading holds it back).
        assertTrue("loaded $buffered ms ahead as the file came back", buffered > 15_000)
        assertEquals("the film read once", 1, upstream.opens("Heat.wav"))
        assertEquals("its two that failed, and the one that read", 3, upstream.opens("Heat.es.srt"))
        // Played (by its own clock: no sound to keep time by on the JVM), its subtitles show, read from memory.
        p.trackSelectionParameters = p.trackSelectionParameters.buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, true).build()
        p.play()
        waitFor("the subtitles showing") { shown.isNotEmpty() }
        assertEquals("Señor", shown.first())
        assertEquals("nobody seeked", 0, seeks)
        assertEquals(3, upstream.opens("Heat.es.srt"))
        assertNull(p.playerError)
    }

    @Test fun subtitlesChosenWhileAFileIsLetGoOfStayWhenItComesBack() {
        val dir = tmp.newFolder("Films")
        val film = wav(File(dir, "Heat.wav"), seconds = 10)
        val es = File(dir, "Heat.es.srt").apply { writeBytes("1\n00:00:00,100 --> 00:00:09,500\nSeñor\n\n".toByteArray()) }
        val en = File(dir, "Heat.en.srt").apply { writeBytes("1\n00:00:00,100 --> 00:00:09,500\nSir\n\n".toByteArray()) }
        val upstream = SubtitleRequestsFail(DefaultDataSource.Factory(context), failures = 2, only = "Heat.es.srt")
        val showAgain = SidecarLoading.ShowAgain()
        val main = android.os.Handler(Looper.getMainLooper())
        var cameBack = false
        val again = SidecarLoading.ReadAgain(
            away = { uri -> main.post { player?.let { p -> showAgain.away(p, uri) { p.trackSelectionParameters = it } } } },
            back = { uri -> main.post { player?.let { p -> showAgain.back(p, uri) { p.trackSelectionParameters = it }; cameBack = true } } },
            waits = longArrayOf(1_500),
        ).also { readAgain = it }
        val sidecars = listOf(Sidecar(Uri.fromFile(es).toString(), "application/x-subrip", "es"), Sidecar(Uri.fromFile(en).toString(), "application/x-subrip", "en"))
        val p = prepared(film, sidecars, SidecarLoading.dataSourceFactory(upstream, again) { pauseFor(it) }, subtitles = "es") {
            showAgain.tracks(it, it.currentTracks) { params -> it.trackSelectionParameters = params }
        }
        waitFor("the Spanish subtitles let go of") { showAgain.holding(p) }
        // The viewer chooses the English ones meanwhile.
        val english = SubtitleTracks.of(p.currentTracks).first { it.track.language == "en" }
        p.trackSelectionParameters = p.trackSelectionParameters.buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
            .setOverrideForType(androidx.media3.common.TrackSelectionOverride(english.group.mediaTrackGroup, english.index)).build()
        waitFor("the Spanish file back") { cameBack }
        settle()
        assertEquals("the viewer's choice stays", listOf("en"), SubtitleTracks.of(p.currentTracks).filter { it.track.selected }.map { it.track.language })
        assertNull(p.playerError)
    }

    @Test fun offTurnsOffTheShowsLanguageChosenBefore() {
        val dir = tmp.newFolder("Films")
        val film = wav(File(dir, "Heat.wav"))
        val srt = File(dir, "Heat.en.srt").apply { writeBytes("1\n00:00:00,100 --> 00:00:00,900\nHello\n\n".toByteArray()) }
        // Each episode starts with the show's language preferred: English, chosen for the show before.
        val p = prepared(film, listOf(Sidecar(Uri.fromFile(srt).toString(), "application/x-subrip", "en")), subtitles = "en")
        assertTrue(SubtitleTracks.of(p.currentTracks).single().track.selected)

        // Media3's own Off alone: English stays on, still ticked in the menu.
        p.trackSelectionParameters = p.trackSelectionParameters.buildUpon()
            .clearOverridesOfType(C.TRACK_TYPE_TEXT).setIgnoredTextSelectionFlags(C.SELECTION_FLAG_FORCED.inv()).build()
        settle()
        assertTrue(SubtitleTracks.of(p.currentTracks).single().track.selected)

        // The menu's Off: none.
        p.trackSelectionParameters = SubtitleTracks.off(p.trackSelectionParameters)
        waitFor("subtitles off") { SubtitleTracks.of(p.currentTracks).none { it.track.selected } }
        assertTrue(p.trackSelectionParameters.preferredTextLanguages.isEmpty())
        assertEquals(0, p.trackSelectionParameters.preferredTextRoleFlags)
    }

    @Test fun theShowsSubtitleLanguageGetsTheFullTrackNotTheForcedOneFlaggedAsTheDefault() {
        // A common way episodes are muxed: "English (Forced)" flagged as the file's default, and the full English
        // track not. The full one was chosen in episode 1 (kept for the show as "en"); episode 2 showed signs only.
        val dir = tmp.newFolder("Films")
        val film = wav(File(dir, "Show S01E02.wav"))
        val forced = File(dir, "Show S01E02.en.forced.srt").apply { writeBytes("1\n00:00:00,100 --> 00:00:00,900\n[SIGN]\n\n".toByteArray()) }
        val full = File(dir, "Show S01E02.en.srt").apply { writeBytes("1\n00:00:00,100 --> 00:00:00,900\nHello\n\n".toByteArray()) }
        val configs = listOf(
            MediaItem.SubtitleConfiguration.Builder(SidecarLoading.mark(Uri.fromFile(forced))).setMimeType("application/x-subrip").setLanguage("en")
                .setSelectionFlags(C.SELECTION_FLAG_DEFAULT or C.SELECTION_FLAG_FORCED).build(),
            MediaItem.SubtitleConfiguration.Builder(SidecarLoading.mark(Uri.fromFile(full))).setMimeType("application/x-subrip").setLanguage("en").build(),
        )
        val p = prepared(film, emptyList(), configs = configs)
        // As the player starts an episode of a show whose subtitles are English.
        p.trackSelectionParameters = showTracks(p.trackSelectionParameters, audio = null, text = "en", captionsOn = false)
        waitFor("the full English track showing") { SubtitleTracks.of(p.currentTracks).any { it.track.selected && !it.track.forced } }
        assertTrue(SubtitleTracks.of(p.currentTracks).none { it.track.selected && it.track.forced })
    }

    private fun settle() {
        repeat(25) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(20))
            Thread.sleep(5)
        }
    }

    private fun waitFor(what: String, done: () -> Boolean) {
        val deadline = System.currentTimeMillis() + 10_000
        while (!done() && System.currentTimeMillis() < deadline) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(20))
            Thread.sleep(5)
        }
        assertTrue("never $what", done())
    }

    /** A pause between tries, given up when the loading thread is interrupted (the film's loads let go), as the player's own is. */
    private fun pauseFor(ms: Long): Boolean = try { Thread.sleep(ms); true } catch (e: InterruptedException) { Thread.currentThread().interrupt(); false }

    /** [upstream], except that the first [failures] requests for each subtitle file (or [only] that one) fail as Google busy does; each file's requests counted. */
    private class SubtitleRequestsFail(private val upstream: DataSource.Factory, private val failures: Int, private val only: String? = null) : DataSource.Factory {
        private val asked = java.util.concurrent.ConcurrentHashMap<String, Int>()
        fun opens(name: String): Int = asked.filterKeys { it.endsWith("/$name") }.values.sum()
        override fun createDataSource(): DataSource = object : DataSource {
            private val inner = upstream.createDataSource()
            override fun addTransferListener(transferListener: TransferListener) = inner.addTransferListener(transferListener)
            override fun open(dataSpec: DataSpec): Long {
                val path = dataSpec.uri.path.orEmpty()
                val n = asked.merge(path, 1, Int::plus)!!
                if (path.endsWith(only?.let { "/$it" } ?: ".srt") && n <= failures) {
                    throw androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException(503, null, null, emptyMap(), dataSpec, ByteArray(0))
                }
                return inner.open(dataSpec)
            }
            override fun read(buffer: ByteArray, offset: Int, length: Int): Int = inner.read(buffer, offset, length)
            override fun getUri(): Uri? = inner.uri
            override fun close() = inner.close()
        }
    }

    /** [upstream], except that the first request for each subtitle file fails as a dropped connection does. */
    private class FirstSubtitleRequestFails(private val upstream: DataSource.Factory) : DataSource.Factory {
        private val failed = java.util.Collections.synchronizedSet(HashSet<String>())
        override fun createDataSource(): DataSource = object : DataSource {
            private val inner = upstream.createDataSource()
            override fun addTransferListener(transferListener: TransferListener) = inner.addTransferListener(transferListener)
            override fun open(dataSpec: DataSpec): Long {
                val path = dataSpec.uri.path.orEmpty()
                if (path.endsWith(".srt") && failed.add(path)) throw java.io.IOException("connection reset")
                return inner.open(dataSpec)
            }
            override fun read(buffer: ByteArray, offset: Int, length: Int): Int = inner.read(buffer, offset, length)
            override fun getUri(): Uri? = inner.uri
            override fun close() = inner.close()
        }
    }

    /**
     * [film] in a player built as PlayerActivity builds its sources ([sources]), with [sidecars] attached
     * and the [subtitles] language chosen from the start (none: Media3's own choice), once it's ready;
     * [tracksChanged] told of its tracks from the start.
     */
    private fun prepared(
        film: File, sidecars: List<Sidecar>,
        sources: DataSource.Factory = SidecarLoading.dataSourceFactory(DefaultDataSource.Factory(context)), subtitles: String? = null,
        configs: List<MediaItem.SubtitleConfiguration> = sidecars.map(Sidecars::configuration),
        tracksChanged: (ExoPlayer) -> Unit = {},
    ): ExoPlayer {
        val p = ExoPlayer.Builder(context)
            .setMediaSourceFactory(DefaultMediaSourceFactory(sources).setSubtitleParserFactory(SidecarLoading.parserFactory()))
            .build()
        player = p
        var failed: PlaybackException? = null
        p.addListener(object : Player.Listener {
            override fun onPlayerError(error: PlaybackException) { failed = error }
            override fun onTracksChanged(tracks: androidx.media3.common.Tracks) = tracksChanged(p)
        })
        p.setMediaItem(
            MediaItem.Builder().setUri(Uri.fromFile(film)).setSubtitleConfigurations(configs).build(),
        )
        if (subtitles != null) p.trackSelectionParameters = p.trackSelectionParameters.buildUpon().setPreferredTextLanguage(subtitles).build()
        p.prepare()
        val deadline = System.currentTimeMillis() + 10_000
        while (p.playbackState != Player.STATE_READY && failed == null && System.currentTimeMillis() < deadline) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(20))
            Thread.sleep(5)
        }
        assertNull(failed?.let { "${it.errorCodeName}: ${it.cause}" })
        assertEquals(Player.STATE_READY, p.playbackState)
        return p
    }

    /** [seconds] of silence as a WAV file ([rate] Hz, [channels] of 16 bits): something Media3 opens with no decoder at all. */
    private fun wav(file: File, seconds: Int = 1, rate: Int = 8_000, channels: Int = 1): File {
        val data = ByteArray(rate * 2 * channels * seconds)
        val header = java.nio.ByteBuffer.allocate(44).order(java.nio.ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray()); putInt(36 + data.size); put("WAVE".toByteArray())
            put("fmt ".toByteArray()); putInt(16); putShort(1); putShort(channels.toShort()); putInt(rate); putInt(rate * 2 * channels); putShort((2 * channels).toShort()); putShort(16)
            put("data".toByteArray()); putInt(data.size)
        }.array()
        file.writeBytes(header + data)
        return file
    }
}
