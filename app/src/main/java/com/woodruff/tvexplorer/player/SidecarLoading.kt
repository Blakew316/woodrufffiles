package com.woodruff.tvexplorer.player

import android.net.Uri
import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.util.Consumer
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSourceException
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.TransferListener
import androidx.media3.extractor.text.CuesWithTiming
import androidx.media3.extractor.text.DefaultSubtitleParserFactory
import androidx.media3.extractor.text.SubtitleParser
import java.io.ByteArrayOutputStream
import java.io.FileNotFoundException
import java.io.IOException
import java.io.InterruptedIOException
import java.net.SocketTimeoutException
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.TimeUnit

/**
 * Subtitle files read safely. Media3 reads a film's subtitle files alongside the film, and by itself
 * a subtitle file it can't read (deleted from Drive since it was found, a dropped connection, a file
 * that isn't really WebVTT) fails the whole film. Here such a file only leaves the film without
 * those subtitles; when the trouble may pass (a dropped connection, Drive busy) it's tried once more
 * at once, then let go of and read again by itself off the film's loading ([ReadAgain]), and shown
 * once it reads ([ShowAgain]). And subtitle files saved in Windows' Western encoding (as many .srt
 * files are) keep their accents: Media3 reads only UTF-8 or UTF-16, which turned "Español" into "Espa�ol".
 */
@OptIn(UnstableApi::class)
internal object SidecarLoading {
    private const val TAG = "Subtitles"

    /**
     * Marks a subtitle file's address as a sidecar's (in its fragment, which no request carries:
     * OkHttp leaves it off, files are opened by their path), so the player's sources know it.
     */
    fun mark(uri: Uri): Uri = uri.buildUpon().fragment(MARK).build()

    /** Whether [uri] is a subtitle file's ([mark]). */
    fun isMarked(uri: Uri?): Boolean = uri?.fragment == MARK

    private const val MARK = "woodruff-sidecar"

    /**
     * [upstream], with subtitle files ([mark]) that can't be read coming back empty instead of failing,
     * once [RETRY_PAUSES_MS] more tries haven't helped where they might ([worthTryingAgain]); with [again],
     * such a file is let go of by the player instead, and read again later by itself ([ReadAgain]). [pause]
     * waits between tries (false: the film is closing, so stop). A subtitle file read in full is kept in
     * memory for as long as this factory (the player's) is in use ([KeptSidecars]): Media3 reads each one
     * again from its start at every rewind past what it still holds (more than 12 s, to before the first
     * line, past the last) and at every try again after a stall, which was a request to Drive for each of
     * a film's subtitle files every time.
     */
    fun dataSourceFactory(upstream: DataSource.Factory, again: ReadAgain? = null, pause: (Long) -> Boolean = ::sleep): DataSource.Factory {
        val kept = KeptSidecars()
        again?.use(upstream, kept)
        return DataSource.Factory { SafeSidecarSource(upstream.createDataSource(), pause, kept, again) }
    }

    /**
     * Subtitle files that still fail after their one short try at a film's start (Google busy, the network
     * blinking: [worthTryingAgain]), read again by themselves, so they show once they read.
     *
     * A subtitle file that read as empty stays empty for the whole film, even after a seek: Media3 keeps
     * what it made of a subtitle file it read to its end, and only one whose reading was let go of part-way
     * is read afresh. And it loads a film no further than a shown subtitle file still loading has got, so
     * no try may wait there. So the player is told such a file is [away] (it lets go of its track, which
     * ends that reading without taking it as finished, and stops holding the film back: [ShowAgain]), and
     * it's read here, [waits] apart, on a thread of its own, never on the film's loading. Once it has read
     * in full it's kept ([KeptSidecars]) and the player is told it's [back]: it takes its track again, and
     * Media3 reads it from memory at once. [away] and [back] are told on the loading thread and this one.
     * Not read again once it's gone (Drive says so, the file isn't there). One per player
     * ([dataSourceFactory]), [stop]ped with it.
     */
    class ReadAgain(
        private val away: (Uri) -> Unit,
        private val back: (Uri) -> Unit,
        private val waits: LongArray = AGAIN_AFTER_MS,
    ) {
        private val timer = Executors.newSingleThreadScheduledExecutor { r -> Thread(r, "subtitles-again").apply { isDaemon = true } }
        @Volatile private var upstream: DataSource.Factory? = null
        @Volatile private var kept: KeptSidecars? = null
        /** The files being read again, by address. */
        private val reading: MutableSet<String> = ConcurrentHashMap.newKeySet()

        /** Reads through [upstream] and keeps what it read in [kept]: the player's ([dataSourceFactory]). */
        internal fun use(upstream: DataSource.Factory, kept: KeptSidecars) {
            this.upstream = upstream
            this.kept = kept
        }

        /** The subtitle file at [uri] still fails, in a way that may pass: let go of for now, and read again in a while. Any thread. */
        fun failed(uri: Uri) {
            away(uri)
            if (reading.add(uri.toString())) later(uri, 0)
        }

        private fun later(uri: Uri, attempt: Int) {
            if (attempt >= waits.size) {
                reading.remove(uri.toString())
                Log.w(TAG, "Couldn't read a subtitle file after ${waits.size} more tries")
                return
            }
            try {
                timer.schedule({ read(uri, attempt) }, waits[attempt], TimeUnit.MILLISECONDS)
            } catch (e: RejectedExecutionException) {
                reading.remove(uri.toString()) // stopped: the player has gone
            }
        }

        private fun read(uri: Uri, attempt: Int) {
            val keep = kept ?: return
            val whole = if (keep.get(uri) != null) null else try {
                whole(uri, keep)
            } catch (e: IOException) {
                if (worthTryingAgain(e)) later(uri, attempt + 1)
                else { reading.remove(uri.toString()); Log.w(TAG, "Couldn't read a subtitle file: ${e.javaClass.simpleName}") }
                return
            }
            reading.remove(uri.toString())
            // One too big to keep (never a real subtitle file) is read by the player from where it is.
            whole?.let { keep.put(uri, it) }
            Log.i(TAG, "Read a subtitle file in full after trouble")
            back(uri)
        }

        /** The whole file at [uri]; null when it's too big for [keep]. */
        private fun whole(uri: Uri, keep: KeptSidecars): ByteArray? {
            val source = checkNotNull(upstream).createDataSource()
            try {
                source.open(DataSpec(uri))
                val out = ByteArrayOutputStream()
                val buffer = ByteArray(16 * 1024)
                while (true) {
                    val n = source.read(buffer, 0, buffer.size)
                    if (n == C.RESULT_END_OF_INPUT) return out.toByteArray()
                    out.write(buffer, 0, n)
                    if (!keep.fits(out.size())) return null
                }
            } finally {
                runCatching { source.close() }
            }
        }

        /** The player has gone: no more tries, and one under way is let go of. */
        fun stop() {
            timer.shutdownNow()
        }
    }

    /**
     * How long after a subtitle file was let go of it's read again ([ReadAgain]), each after the last try:
     * a few seconds first (most trouble at a film's start is over by then), then less and less often, for
     * about ten minutes.
     */
    val AGAIN_AFTER_MS = longArrayOf(3_000, 10_000, 30_000, 60_000, 60_000, 60_000, 60_000, 60_000, 60_000, 60_000)

    /**
     * How long a subtitle file that still fails waits for the player to let go of its track ([ReadAgain])
     * before it reads as empty after all: the player does at once when it shows (as soon as the film's
     * tracks are known), and Media3 lets go of one that doesn't by itself. Only a player that doesn't
     * listen waits this long; meanwhile the film loads no further than it already has.
     */
    const val AWAY_WAIT_MS = 10_000L

    /**
     * The player's side of [ReadAgain]: the track of a subtitle file that's [away] is let go of while it
     * shows (the subtitles off, which they were in effect: nothing could show), and taken again once the
     * file is [back], which Media3 then reads from memory, at once, and shows. Nothing else is touched (a
     * seek, every renderer feels: a hitch in the picture and the sound, and it wouldn't have read it again
     * anyway). Track settings are set through [apply]: the player's own, not the viewer's. Main thread.
     */
    class ShowAgain {
        /** Files said to be away and not yet let go of (the film's tracks not known yet), by address. */
        private val pending = LinkedHashSet<String>()
        /** The file let go of, by address; null when none is. */
        private var file: String? = null
        /** The track settings to go back to. */
        private var back: androidx.media3.common.TrackSelectionParameters? = null
        /** They, with the subtitles let go of, as they were set. */
        private var without: androidx.media3.common.TrackSelectionParameters? = null
        /** The film they were let go of in. */
        private var item: String? = null

        /** The file at [uri] still fails: its track is let go of if it shows in [p], now or once the film's tracks are known ([tracks]). */
        fun away(p: androidx.media3.common.Player, uri: Uri, apply: (androidx.media3.common.TrackSelectionParameters) -> Unit) {
            pending += uri.toString()
            letGo(p, p.currentTracks, apply)
        }

        /** [p]'s tracks changed: a file said to be away that shows now is let go of. */
        fun tracks(p: androidx.media3.common.Player, tracks: androidx.media3.common.Tracks, apply: (androidx.media3.common.TrackSelectionParameters) -> Unit) {
            letGo(p, tracks, apply)
        }

        private fun letGo(p: androidx.media3.common.Player, tracks: androidx.media3.common.Tracks, apply: (androidx.media3.common.TrackSelectionParameters) -> Unit) {
            if (pending.isEmpty()) return
            // Listed but not showing: Media3 let go of its reading itself, and reads it afresh if it's chosen.
            pending.removeAll { listed(tracks, Uri.parse(it)) && !shows(tracks, Uri.parse(it)) }
            val showing = pending.firstOrNull { shows(tracks, Uri.parse(it)) } ?: return
            pending -= showing
            if (holding(p)) return
            val params = p.trackSelectionParameters
            val off = params.buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true).build()
            file = showing
            back = params
            without = off
            item = p.currentMediaItem?.mediaId
            apply(off)
        }

        /**
         * The file at [uri] read in full: its track taken again in [p] if it's the one let go of, unless the
         * settings changed meanwhile (the viewer chose other subtitles, the next episode began).
         */
        fun back(p: androidx.media3.common.Player, uri: Uri, apply: (androidx.media3.common.TrackSelectionParameters) -> Unit) {
            pending -= uri.toString()
            if (file != uri.toString()) return
            val params = back ?: return
            val held = holding(p)
            letGoOfNothing()
            if (held) apply(params)
        }

        /** Whether [p]'s subtitles are let go of here now (as they were set, in the same film): nothing else is to put them back meanwhile. */
        fun holding(p: androidx.media3.common.Player): Boolean =
            back != null && p.trackSelectionParameters == without && p.currentMediaItem?.mediaId == item

        /** [params], or as they were before the subtitles were let go of here: what to keep for the player made again (a look at the doorbell). */
        fun kept(params: androidx.media3.common.TrackSelectionParameters): androidx.media3.common.TrackSelectionParameters =
            back?.takeIf { params == without } ?: params

        private fun letGoOfNothing() {
            file = null
            back = null
            without = null
            item = null
        }

        /** A new player, or none. */
        fun reset() {
            pending.clear()
            letGoOfNothing()
        }
    }

    /** Whether [tracks] list the subtitle file at [uri] (a [mark]ed address), showing or not ([shows]). */
    private fun listed(tracks: androidx.media3.common.Tracks, uri: Uri): Boolean = textTracks(tracks, uri).any()

    /**
     * Whether the subtitle track showing in [tracks] is the file at [uri] (a [mark]ed address): each file
     * beside a film is named by its address ([Sidecars.configuration]), which Media3 puts after its own
     * number for the film's part it comes from ("1:…").
     */
    fun shows(tracks: androidx.media3.common.Tracks, uri: Uri): Boolean = textTracks(tracks, uri).any { (g, i) -> g.isTrackSelected(i) }

    /** The subtitle tracks in [tracks] that are the file at [uri]: each as its group and its place there. */
    private fun textTracks(tracks: androidx.media3.common.Tracks, uri: Uri): Sequence<Pair<androidx.media3.common.Tracks.Group, Int>> {
        val address = uri.toString()
        return tracks.groups.asSequence().filter { it.type == C.TRACK_TYPE_TEXT }.flatMap { g ->
            (0 until g.length).asSequence().filter { i -> g.getTrackFormat(i).id.let { it == address || it?.endsWith(":$address") == true } }.map { g to it }
        }
    }

    /**
     * The subtitle files read in full, by address (the player's: as long as it plays). At most
     * [MAX_FILE_BYTES] each (a subtitle file is text: a few hundred KB at most) and [MAX_BYTES] in all,
     * the ones read longest ago making way. Shared by the player's loading threads.
     */
    internal class KeptSidecars(private val maxBytes: Int = MAX_BYTES, private val maxFileBytes: Int = MAX_FILE_BYTES) {
        private val files = LinkedHashMap<String, ByteArray>(8, 0.75f, true)
        private var bytes = 0

        @Synchronized fun get(uri: Uri): ByteArray? = files[uri.toString()]

        /** Whether a file of [size] bytes so far may still be kept. */
        fun fits(size: Int): Boolean = size <= maxFileBytes

        @Synchronized fun put(uri: Uri, data: ByteArray) {
            if (!fits(data.size)) return
            files.remove(uri.toString())?.let { bytes -= it.size }
            files[uri.toString()] = data
            bytes += data.size
            val oldest = files.entries.iterator()
            while (bytes > maxBytes && oldest.hasNext()) {
                val e = oldest.next()
                bytes -= e.value.size
                oldest.remove()
            }
        }
    }

    const val MAX_FILE_BYTES = 4 * 1024 * 1024
    const val MAX_BYTES = 16 * 1024 * 1024

    /**
     * The pauses before each further try at a subtitle file that failed in a way that may pass: a
     * moment's network trouble at a film's start doesn't leave its subtitles empty. One short one: the
     * film waits for it. Media3 loads a film no further than its shown subtitle file has got while that
     * file is still loading, so the film's own buffering stood still through every pause, and its start
     * waited 7 s and more (1, 2 and 4 s, and each try's own wait) on a subtitle file Drive was slow with.
     * A file still failing after it is let go of by the player and read again by itself, off the film's
     * loading ([ReadAgain]); without that, it reads as empty for the rest of the film (Media3 keeps what it
     * made of it: a seek doesn't read it again).
     */
    val RETRY_PAUSES_MS = longArrayOf(250)

    /**
     * Whether trying a subtitle file again may work where [e] failed: a dropped or timed-out
     * connection, a name that didn't resolve, no Google token just now, Drive busy (429, 5xx) or
     * asking to try again (408). Not a file that's gone, refused or not allowed (other answers, a file
     * not found), nor the film closing (the loading thread interrupted): those read as empty at once.
     */
    fun worthTryingAgain(e: IOException): Boolean {
        val causes = generateSequence<Throwable>(e) { it.cause }.take(10).toList()
        val http = causes.firstNotNullOfOrNull { it as? HttpDataSource.InvalidResponseCodeException }?.responseCode
        if (http != null) return http == 408 || http == 429 || http >= 500
        if (causes.any { it is FileNotFoundException || (it is InterruptedIOException && it !is SocketTimeoutException) }) return false
        return causes.none { it is DataSourceException && it.reason in NOT_AGAIN }
    }

    /** What another try can't change: the file isn't there, can't be read here, or isn't what was asked for. */
    private val NOT_AGAIN = setOf(
        PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND,
        PlaybackException.ERROR_CODE_IO_NO_PERMISSION,
        PlaybackException.ERROR_CODE_IO_CLEARTEXT_NOT_PERMITTED,
        PlaybackException.ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE,
        PlaybackException.ERROR_CODE_IO_INVALID_HTTP_CONTENT_TYPE,
    )

    /** Waits [ms] on the loading thread; false when it's interrupted (the film closing, its loads let go). */
    private fun sleep(ms: Long): Boolean = try {
        Thread.sleep(ms)
        true
    } catch (e: InterruptedException) {
        Thread.currentThread().interrupt()
        false
    }

    /**
     * How the player reads subtitles (in files beside the film, or inside it): Media3's own parsers,
     * given text in UTF-8 ([readable]), and never failing the film over a subtitle that doesn't parse.
     */
    fun parserFactory(inner: SubtitleParser.Factory = DefaultSubtitleParserFactory()): SubtitleParser.Factory = SafeParserFactory(inner)

    /**
     * Subtitle text as UTF-8: as it is when it's UTF-8 already, or starts with a byte-order mark
     * (UTF-8 or UTF-16, which Media3 reads itself); otherwise it was saved in Windows' Western
     * encoding (Windows-1252, the usual one for .srt files in English, Spanish, French, German and
     * the like), and is turned into UTF-8. Visible for tests.
     */
    fun readable(data: ByteArray, offset: Int, length: Int): ByteArray? {
        if (length <= 0 || hasByteOrderMark(data, offset, length)) return null
        val utf8 = Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT)
        try {
            utf8.decode(ByteBuffer.wrap(data, offset, length))
            return null
        } catch (e: CharacterCodingException) {
            // Not UTF-8: read below as Windows-1252.
        }
        val text = String(data, offset, length, WESTERN)
        return text.toByteArray(Charsets.UTF_8)
    }

    private fun hasByteOrderMark(d: ByteArray, o: Int, n: Int): Boolean =
        (n >= 3 && d[o] == 0xEF.toByte() && d[o + 1] == 0xBB.toByte() && d[o + 2] == 0xBF.toByte()) ||
            (n >= 2 && ((d[o] == 0xFE.toByte() && d[o + 1] == 0xFF.toByte()) || (d[o] == 0xFF.toByte() && d[o + 1] == 0xFE.toByte())))

    /** Windows' Western encoding, or Latin-1 (its near twin) on a TV that somehow lacks it. */
    private val WESTERN: Charset by lazy { runCatching { Charset.forName("windows-1252") }.getOrDefault(Charsets.ISO_8859_1) }

    /** Formats written as text, in an encoding of their own choosing (the rest are pictures, or say theirs). */
    private val TEXT_FORMATS = setOf(MimeTypes.APPLICATION_SUBRIP, MimeTypes.TEXT_SSA, MimeTypes.TEXT_VTT)

    private class SafeParserFactory(private val inner: SubtitleParser.Factory) : SubtitleParser.Factory {
        override fun supportsFormat(format: Format): Boolean = inner.supportsFormat(format)
        override fun getCueReplacementBehavior(format: Format): Int = inner.getCueReplacementBehavior(format)
        override fun create(format: Format): SubtitleParser = SafeParser(inner.create(format), format.sampleMimeType in TEXT_FORMATS)
    }

    private class SafeParser(private val inner: SubtitleParser, private val text: Boolean) : SubtitleParser {
        override fun parse(data: ByteArray, offset: Int, length: Int, outputOptions: SubtitleParser.OutputOptions, output: Consumer<CuesWithTiming>) {
            try {
                val fixed = if (text) readable(data, offset, length) else null
                if (fixed != null) inner.parse(fixed, 0, fixed.size, outputOptions, output)
                else inner.parse(data, offset, length, outputOptions, output)
            } catch (e: Exception) {
                // A subtitle that doesn't parse (a .vtt without its header, a damaged file) shows nothing.
                Log.w(TAG, "Couldn't read these subtitles", e)
            }
        }

        override fun reset() = inner.reset()
        override fun getCueReplacementBehavior(): Int = inner.cueReplacementBehavior
    }

    /**
     * A source that reads subtitle files ([mark]) like any other, except that one it can't open
     * reads as empty, and one cut short mid-read ends where it was cut, unless trying again may help
     * ([worthTryingAgain]): then it's tried again ([RETRY_PAUSES_MS]), from where it got to. A first
     * try that fails opens as a file of unknown length, and the try comes as it's read, on its own
     * loading thread (the film's loading waits for it all the same: see [RETRY_PAUSES_MS]); one still
     * failing after them goes to [again], and waits for the player to let go of it ([letGo]). One read in
     * full is kept ([kept]) and read from memory from then on. Everything else passes straight through.
     */
    private class SafeSidecarSource(
        private val inner: DataSource,
        private val pause: (Long) -> Boolean,
        private val kept: KeptSidecars,
        private val again: ReadAgain?,
    ) : DataSource {
        private var sidecar = false
        private var empty = false
        /** Not open: the last try failed, and the next is due as it's read ([reconnect]). */
        private var pending = false
        private var spec: DataSpec? = null
        /** Bytes read so far: a try after a dropped connection carries on from there. */
        private var done = 0L
        /** Further tries made (each after its pause). */
        private var tries = 0
        /** Read from memory instead ([KeptSidecars]): the whole file, read from [memoryAt] up to [memoryEnd]. */
        private var memory: ByteArray? = null
        private var memoryAt = 0
        private var memoryEnd = 0
        /** The file as it's read from its first byte, kept once it has all come; null when it won't be. */
        private var collected: ByteArrayOutputStream? = null
        /**
         * How long the whole file is, as its answer said; [C.LENGTH_UNSET] while unknown. Media3 reads a
         * subtitle file of known length to its last byte and no further: it never asks for the end that
         * [keepWhole] waited for, so none was kept, and every try again asked Drive for each of them.
         */
        private var whole = C.LENGTH_UNSET.toLong()

        override fun addTransferListener(transferListener: TransferListener) = inner.addTransferListener(transferListener)

        override fun open(dataSpec: DataSpec): Long {
            spec = dataSpec
            sidecar = isMarked(dataSpec.uri)
            letGo = false
            empty = false
            pending = false
            done = 0
            tries = 0
            memory = null
            collected = null
            whole = C.LENGTH_UNSET.toLong()
            if (!sidecar) return inner.open(dataSpec)
            // Read in full before: from memory, nothing asked of Drive.
            kept.get(dataSpec.uri)?.let { return fromMemory(it, dataSpec) }
            // Read from its start to its end, it's kept as it comes in.
            if (dataSpec.position == 0L && dataSpec.length == C.LENGTH_UNSET.toLong()) collected = ByteArrayOutputStream()
            return try {
                inner.open(dataSpec).also { if (collected != null) whole = it }
            } catch (e: IOException) {
                runCatching { inner.close() }
                if (worthTryingAgain(e)) {
                    Log.w(TAG, "Couldn't read a subtitle file, trying again: ${e.javaClass.simpleName}")
                    pending = true
                    C.LENGTH_UNSET.toLong()
                } else {
                    Log.w(TAG, "Couldn't read a subtitle file: ${e.javaClass.simpleName}")
                    empty = true
                    collected = null
                    0
                }
            }
        }

        override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
            val n = readOrEnd(buffer, offset, length)
            // Still failing (it may pass): the player lets go of it, and this reading ends without taking it as
            // the whole file (Media3 would never read it again); else it reads as empty, as with no player.
            if (n == C.RESULT_END_OF_INPUT && letGo) {
                letGo = false
                spec?.uri?.let { uri -> again?.failed(uri) }
                if (!pause(AWAY_WAIT_MS)) throw InterruptedIOException("Let go of until it reads")
            }
            return n
        }

        /** Whether this file still failed in a way that may pass, after its tries: the player is to let go of it. */
        private var letGo = false

        private fun letGo() {
            if (again != null) letGo = true
        }

        private fun readOrEnd(buffer: ByteArray, offset: Int, length: Int): Int {
            memory?.let { whole ->
                if (memoryAt >= memoryEnd) return C.RESULT_END_OF_INPUT
                val n = minOf(length, memoryEnd - memoryAt)
                System.arraycopy(whole, memoryAt, buffer, offset, n)
                memoryAt += n
                return n
            }
            if (empty) return C.RESULT_END_OF_INPUT
            if (!sidecar) return inner.read(buffer, offset, length)
            while (true) {
                if (pending && !reconnect()) return C.RESULT_END_OF_INPUT
                try {
                    val n = inner.read(buffer, offset, length)
                    if (n > 0) {
                        done += n
                        collect(buffer, offset, n)
                        // Its last byte: kept now, as Media3 won't read on to its end.
                        if (whole != C.LENGTH_UNSET.toLong() && done >= whole) keepWhole()
                    } else if (n == C.RESULT_END_OF_INPUT) keepWhole()
                    return n
                } catch (e: IOException) {
                    runCatching { inner.close() }
                    val passing = worthTryingAgain(e)
                    if (!passing || tries >= RETRY_PAUSES_MS.size) {
                        Log.w(TAG, "A subtitle file was cut short: ${e.javaClass.simpleName}")
                        empty = true
                        collected = null // cut short: not the whole file
                        if (passing) letGo()
                        return C.RESULT_END_OF_INPUT
                    }
                    Log.w(TAG, "A subtitle file was cut short, trying again: ${e.javaClass.simpleName}")
                    pending = true
                }
            }
        }

        /** [whole] (kept in memory) as the answer to [dataSpec]: the part it asks for. */
        private fun fromMemory(whole: ByteArray, dataSpec: DataSpec): Long {
            memory = whole
            memoryAt = dataSpec.position.coerceIn(0L, whole.size.toLong()).toInt()
            memoryEnd = if (dataSpec.length == C.LENGTH_UNSET.toLong()) whole.size
            else minOf(whole.size.toLong(), memoryAt + dataSpec.length).toInt()
            return (memoryEnd - memoryAt).toLong()
        }

        /** [n] more bytes of the file, for keeping it ([collected]); a file too big to keep stops being collected. */
        private fun collect(b: ByteArray, off: Int, n: Int) {
            val c = collected ?: return
            if (!kept.fits(c.size() + n)) { collected = null; return }
            c.write(b, off, n)
        }

        /** The whole file has come: kept for the next time it's read. */
        private fun keepWhole() {
            val c = collected ?: return
            collected = null
            spec?.let { kept.put(it.uri, c.toByteArray()) }
        }

        /**
         * The next tries, each after its pause, from where reading got to: true once one opens; false
         * when none did, or the film is closing ([pause] said so), and it reads as ending here.
         */
        private fun reconnect(): Boolean {
            val at = spec
            // Whether the trouble may still pass (not the film closing, nor the file gone): read again later.
            var passing = true
            while (at != null && tries < RETRY_PAUSES_MS.size) {
                if (!pause(RETRY_PAUSES_MS[tries++])) { passing = false; break }
                try {
                    val length = inner.open(if (done > 0) at.subrange(done) else at)
                    // The first answer that came says how long the whole file is.
                    if (done == 0L && collected != null) whole = length
                    pending = false
                    return true
                } catch (e: IOException) {
                    runCatching { inner.close() }
                    if (!worthTryingAgain(e)) { passing = false; break }
                }
            }
            Log.w(TAG, "Couldn't read a subtitle file: it stays empty for this start")
            pending = false
            empty = true
            collected = null
            if (passing) letGo()
            return false
        }

        override fun getUri(): Uri? = if (empty || pending || memory != null) spec?.uri else inner.uri

        override fun getResponseHeaders(): Map<String, List<String>> = if (empty || pending || memory != null) emptyMap() else inner.responseHeaders

        override fun close() {
            try {
                // A subtitle file's trouble closing is no more the film's than its trouble reading.
                // One read from memory never opened anything.
                if (memory == null) { if (sidecar) runCatching { inner.close() } else inner.close() }
            } finally {
                spec = null
                letGo = false
                empty = false
                pending = false
                sidecar = false
                done = 0
                tries = 0
                memory = null
                collected = null
                whole = C.LENGTH_UNSET.toLong()
            }
        }
    }
}
