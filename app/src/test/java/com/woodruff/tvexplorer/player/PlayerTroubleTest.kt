package com.woodruff.tvexplorer.player

import android.app.Application
import android.media.AudioManager
import android.os.Looper
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.woodruff.tvexplorer.cloud.GoogleAuth
import com.woodruff.tvexplorer.nowplaying.NowPlaying
import com.woodruff.tvexplorer.settings.SecretStore
import com.woodruff.tvexplorer.settings.StandInKeystore
import com.woodruff.tvexplorer.update.Restore
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import java.io.File
import java.time.Duration

/**
 * The player when something goes wrong or someone acts at an awkward moment: moving on while a film
 * waits to try again, a sound output dropping as an update comes, the Drive sign-in put right from the
 * phone, the tracks and speed after a look at the doorbell, OK held a little long, a scrub left
 * half-chosen as an episode ends, and Watch together's messages. A real PlayerActivity and ExoPlayer
 * over sound files standing in for films (Media3 opens them with no decoder), their sound off where
 * they play, so the player keeps time by its own clock on the JVM.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], qualifiers = "w960dp-h540dp-land-television-xhdpi")
class PlayerTroubleTest {
    @get:Rule val tmp = TemporaryFolder()
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val opened = ArrayList<ActivityController<PlayerActivity>>()
    private val letGo = ArrayList<ExoPlayer>()

    // The loading ring stands still (Reduce motion): turning for ever, it would keep the JVM's main thread busy.
    @Before fun nothingPlaysYet() { NowPlaying.ownPlayer = null; com.woodruff.tvexplorer.ui.motion.AppMotion.reduced = true }

    @After fun closeThePlayers() {
        opened.asReversed().forEach { if (!it.get().isDestroyed) it.close() }
        letGo.forEach { it.release() }
        idle(50)
        NowPlaying.ownPlayer = null
        com.woodruff.tvexplorer.ui.motion.AppMotion.reduced = false
    }

    // ---- Moving on while a film waits to try again ------------------------------------------------

    @Test fun movingOnWhileAFilmWaitsToTryAgainWhereItWasLoadsTheNextOne() {
        val first = wav(File(tmp.root, "Backyard Science S01E01.wav"))
        val c = open(first, wav(File(tmp.root, "Backyard Science S01E02.wav")), at = 60_000)
        val p = ready(c, 60_000)
        val view = playerView(c)
        // A film that has played here (its sound would race to its end on the JVM, so it's only said so).
        @Suppress("UNCHECKED_CAST")
        (PlayerActivity::class.java.getDeclaredField("playedHere").apply { isAccessible = true }.get(c.get()) as HashSet<String>) += first.path
        view.hideController()
        var controlsUp: Boolean? = null
        var next: com.woodruff.tvexplorer.nowplaying.CommandResult? = null
        p.addListener(object : Player.Listener {
            override fun onPlaybackStateChanged(state: Int) {
                // As it stops: the ring, not Media3's controls and Play button over the frozen picture.
                if (state == Player.STATE_IDLE && controlsUp == null) controlsUp = view.isControllerFullyVisible
            }

            override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                // Next on the phone while it waits for its try in place, a second away.
                if (next != null) return
                silence(p)
                next = NowPlaying.command(app, com.woodruff.tvexplorer.nowplaying.PlayerCommand.NEXT)
            }
        })
        // Its file went (a USB drive pulled), and the player jumps past what it holds as it plays on: trouble of
        // the film's own, in a film that has played, so it's tried again where it was in a moment.
        p.play()
        stopsOverItsOwnTrouble(p, first)
        waitFor("Next pressed", p) { next != null }
        assertTrue("the phone's Next went to the player: $next", next is com.woodruff.tvexplorer.nowplaying.CommandResult.Done)
        assertEquals("the controls stay down", false, controlsUp)
        // The next episode loads and plays, not its title alone.
        waitFor("the next episode loaded", p) { p.currentMediaItemIndex == 1 && p.playbackState == Player.STATE_READY }
        assertNull(p.playerError)
        assertTrue("Media3's controls come up by themselves again", view.controllerAutoShow)
    }

    @Test fun aPlayerBeingLetGoIgnoresWhatItSaysAsItGoes() {
        // Released in onStop, a player that takes over half a second says it "timed out": no reason to
        // try again, take the sound back, or move on. Here: one let go of, whose film then fails.
        val first = wav(File(tmp.root, "Midnight Harbor (2024).wav"))
        val c = open(first, wav(File(tmp.root, "Heat (1995).wav")), at = 60_000)
        val p = ready(c, 60_000)
        PlayerActivity::class.java.getDeclaredField("player").apply { isAccessible = true }.set(c.get(), null)
        letGo += p
        stopsOverItsOwnTrouble(p, first)
        waitFor("stopped over its trouble", p) { p.playerError != null }
        idle(300)
        assertEquals("not moved on to the next film", 0, p.currentMediaItemIndex)
        assertEquals(Player.STATE_IDLE, p.playbackState)
    }

    // ---- An update while the sound output drops ---------------------------------------------------

    @Test fun aFilmPausedForAMomentByItsSoundOutputCountsAsPlayingForAnUpdate() {
        val c = open(wav(File(tmp.root, "Midnight Harbor (2024).wav")), at = 60_000)
        val p = playing(c, 60_000)
        // A soundbar reading the HDMI connection again: Android pauses the film for a moment.
        app.sendBroadcast(android.content.Intent(AudioManager.ACTION_AUDIO_BECOMING_NOISY))
        waitFor("paused by Android", p) { !p.playWhenReady }
        val route = c.get().restoreRoute() as Restore.Film
        // Playing, so no update interrupts it: one that came then put it back paused, for good.
        assertTrue(route.playing)
    }

    // ---- The Drive sign-in put right from the phone -----------------------------------------------

    @Test fun aFilmStoppedForTheDriveSignInPlaysOnceTheTvIsSignedInAgain() {
        val secrets = StandInKeystore(app)
        secrets.use()
        try {
            SecretStore.get(app).apply { put(GoogleAuth.K_CLIENT_ID, "123-abc.apps.googleusercontent.com"); put(GoogleAuth.K_CLIENT_SECRET, "secret") }
            val c = open(wav(File(tmp.root, "Midnight Harbor (2024).wav")), at = 60_000)
            val p = ready(c, 60_000)
            // As it is at "Sign in to Google Drive again": idle, no more tries.
            val stall = PlayerActivity::class.java.getDeclaredField("stall").apply { isAccessible = true }
            stall.set(c.get(), Stall.SIGNED_OUT)
            p.stop()
            idle(100)
            assertEquals(Player.STATE_IDLE, p.playbackState)
            // Signed in again without leaving the film: a sign-in handed over by the Woodruff app (or the phone's sign-in sheet).
            assertTrue(GoogleAuth.receive(app, GoogleAuth.Grant.DRIVE, "refresh-again", GoogleAuth.Grant.DRIVE.scope, System.currentTimeMillis()))
            waitFor("the film loaded again", p) { p.playbackState == Player.STATE_READY }
            assertNull("the card goes", stall.get(c.get()))
        } finally {
            secrets.putBack()
        }
    }

    // ---- Coming back to the player -----------------------------------------------------------------

    @Test fun theTracksAndSpeedChosenComeBackAfterALookAtTheDoorbell() {
        val c = open(wav(File(tmp.root, "Midnight Harbor (2024).wav")), at = 60_000)
        val p = ready(c, 60_000)
        p.setPlaybackSpeed(1.25f)
        val sound = p.currentTracks.groups.first { it.type == C.TRACK_TYPE_AUDIO }
        p.trackSelectionParameters = p.trackSelectionParameters.buildUpon().setOverrideForType(TrackSelectionOverride(sound.mediaTrackGroup, 0)).build()
        idle(100)
        // The doorbell's card OK'd: the camera covers the player, then Back.
        c.pause().stop()
        c.restart().resume()
        val again = ready(c, 60_000)
        assertEquals(1.25f, again.playbackParameters.speed)
        assertTrue("the sound track chosen", again.trackSelectionParameters.overrides.values.any { it.type == C.TRACK_TYPE_AUDIO })
    }

    @Test fun aStopThatKeepsNothingLeavesTheLastStopAsItWas() {
        // Opened and left untouched twice (the app row, and out again): the family's progress saved on another TV
        // between the two stops is newer than this TV's last stop, and must stay so.
        val c = open(wav(File(tmp.root, "Midnight Harbor (2024).wav")), at = 60_000)
        ready(c, 60_000)
        c.pause().stop()
        val first = stoppedAt(c)
        assertNotNull(first)
        Thread.sleep(20)
        c.restart().resume()
        ready(c, 60_000)
        c.pause().stop()
        assertEquals(first, stoppedAt(c))
    }

    // ---- Presses at an awkward moment ------------------------------------------------------------

    @Test fun okHeldOnUpNextStartsTheNextEpisodeWithoutTheControls() {
        val c = open(wav(File(tmp.root, "Backyard Science S01E01.wav")), wav(File(tmp.root, "Backyard Science S01E02.wav")), at = 178_500)
        val p = playing(c, 178_500)
        val view = playerView(c)
        waitFor("Up next", p) { !view.useController }
        // OK pressed and held: its first press plays the next episode, its repeats come after.
        c.get().dispatchKeyEvent(KeyEvent(0, 0, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER, 0))
        idle(50)
        assertEquals(1, p.currentMediaItemIndex)
        // (Media3 brings its controls up as the next episode starts, paused a moment: those time out by themselves.)
        view.hideController()
        for (repeat in 1..3) c.get().dispatchKeyEvent(KeyEvent(0, 0, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER, repeat))
        c.get().dispatchKeyEvent(KeyEvent(0, 0, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_CENTER, 0))
        idle(50)
        assertFalse("the controls stay down over the new episode", view.isControllerFullyVisible)
    }

    @Test fun aSpotHalfChosenAsTheEpisodeEndsIsDroppedForUpNext() {
        val c = open(wav(File(tmp.root, "Backyard Science S01E01.wav")), wav(File(tmp.root, "Backyard Science S01E02.wav")), at = 179_700)
        val p = ready(c, 179_700)
        val view = playerView(c)
        view.showController()
        val bar = view.findViewById<TvTimeBar>(androidx.media3.ui.R.id.exo_progress)
        bar.requestFocus()
        idle(50)
        assertTrue(bar.isFocused)
        silence(p)
        idle(50)
        asEpisodes(p)
        p.play()
        // Left on the scrub bar, a moment before the end: the spot isn't landed yet as Up next comes.
        c.get().dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_LEFT))
        c.get().dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_LEFT))
        assertTrue(bar.isScrubbing)
        waitFor("Up next", p) { !view.useController }
        idle(300)
        assertFalse(bar.isScrubbing)
        assertEquals("the finished episode stays at its end", 0, p.currentMediaItemIndex)
        assertTrue("at ${p.currentPosition}", p.currentPosition >= 179_000)
    }

    // ---- Watch together -----------------------------------------------------------------------------

    @Test fun onlyAPlayerStartedForAWatchTogetherFollowsTheLeader() {
        val e1 = wav(File(tmp.root, "Backyard Science S01E01.wav"))
        val e2 = wav(File(tmp.root, "Backyard Science S01E02.wav"))
        // Started here by itself (after leaving a Watch together of episode 2): the leader's messages aren't for it.
        val own = open(e1, e2, at = 60_000)
        val p = ready(own, 60_000)
        WatchSync.receive(WatchSync.Update(e2.path, 30_000, playing = false, sentAt = System.currentTimeMillis()))
        idle(200)
        assertEquals("not pulled to the leader's episode", 0, p.currentMediaItemIndex)
        own.close()
        // Started for the Watch together: it follows.
        val follower = open(e1, e2, at = 60_000, follows = true)
        val f = ready(follower, 60_000)
        WatchSync.receive(WatchSync.Update(e2.path, 30_000, playing = false, sentAt = System.currentTimeMillis()))
        waitFor("on the leader's episode", f) { f.currentMediaItemIndex == 1 }
    }

    @Test fun aWatchTogetherMessageOlderThanOneAppliedIsDropped() {
        val e1 = wav(File(tmp.root, "Backyard Science S01E01.wav"))
        val c = open(e1, at = 60_000, follows = true)
        val p = ready(c, 60_000)
        val now = System.currentTimeMillis()
        // The leader paused just after its 10 s message went out, and the pause arrived first.
        WatchSync.receive(WatchSync.Update(e1.path, 60_000, playing = false, sentAt = now))
        idle(100)
        WatchSync.receive(WatchSync.Update(e1.path, 59_500, playing = true, sentAt = now - 500))
        idle(200)
        assertFalse("still paused with the leader", p.playWhenReady)
    }

    @Test fun aFollowerAtItsEpisodesEndAMomentBeforeTheLeaderWaitsThere() {
        val e1 = wav(File(tmp.root, "Backyard Science S01E01.wav"))
        val c = open(e1, wav(File(tmp.root, "Backyard Science S01E02.wav")), at = 179_000, follows = true)
        val p = playing(c, 179_000)
        val view = playerView(c)
        waitFor("Up next", p) { !view.useController }
        // The leader, a second and a half behind, says it's playing: the follower waits at its end, Up next up.
        WatchSync.receive(WatchSync.Update(e1.path, 178_500, playing = true, sentAt = System.currentTimeMillis()))
        idle(300)
        assertEquals("not on into the next episode", 0, p.currentMediaItemIndex)
        assertFalse(p.playWhenReady)
        assertFalse("Up next still up", view.useController)
    }

    @Test fun aLeaderTellsTheOthersItsPlayingOnlyWhileItMovesOn() {
        assertTrue(leaderPlaying(true, Player.STATE_READY, null))
        // A seek's moment of loading: still playing, so the others don't pause at every jump.
        assertTrue(leaderPlaying(true, Player.STATE_BUFFERING, 300))
        assertTrue(leaderPlaying(true, Player.STATE_BUFFERING, null))
        // Loading longer than the others' leeway, or waiting to try again: not playing.
        assertFalse(leaderPlaying(true, Player.STATE_BUFFERING, LEADER_WAIT_MS))
        assertFalse(leaderPlaying(true, Player.STATE_IDLE, null))
        assertFalse(leaderPlaying(false, Player.STATE_READY, null))
    }

    // ---- How it's driven ----------------------------------------------------------------------------

    /** The player on screen on [files] (sound files), paused at [at] as a film put back after an update; [follows]: for a Watch together. */
    private fun open(vararg files: File, at: Long, follows: Boolean = false): ActivityController<PlayerActivity> {
        val paths = files.map { it.path }
        val intent = PlayerActivity.intent(app, paths, files.map { it.nameWithoutExtension }, paths.first(), positionMs = at, follows = follows)
            .putExtra(Restore.EXTRA_PAUSED, true)
        return Robolectric.buildActivity(PlayerActivity::class.java, intent).setup().also(opened::add)
    }

    private fun playerView(c: ActivityController<PlayerActivity>): PlayerView {
        fun find(v: View): PlayerView? = v as? PlayerView ?: (v as? ViewGroup)?.let { g -> (0 until g.childCount).firstNotNullOfOrNull { find(g.getChildAt(it)) } }
        return find(c.get().window.decorView)!!
    }

    private fun ready(c: ActivityController<PlayerActivity>, atMs: Long): ExoPlayer {
        val p = playerView(c).player as ExoPlayer
        waitFor("ready at $atMs", p) {
            p.isCommandAvailable(Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM) && p.playbackState == Player.STATE_READY && kotlin.math.abs(p.currentPosition - atMs) <= 20
        }
        return p
    }

    /** Ready at [atMs], then playing by the player's own clock (its sound off: it would race to its end on the JVM). */
    private fun playing(c: ActivityController<PlayerActivity>, atMs: Long): ExoPlayer {
        val p = ready(c, atMs)
        silence(p)
        p.play()
        waitFor("playing", p) { p.isPlaying }
        asEpisodes(p)
        return p
    }

    private fun silence(p: ExoPlayer) {
        p.trackSelectionParameters = p.trackSelectionParameters.buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, true).build()
    }

    /** [file] gone (a USB drive pulled) and a jump past what the player holds: it fails to open it again. */
    private fun stopsOverItsOwnTrouble(p: ExoPlayer, file: File) {
        assertTrue(file.delete())
        p.seekTo(170_000)
    }

    /** The remote's menu key, Down to "Play next" (under Speed), and OK. */

    /** Pauses at each item's end for Up next, as a video does (sound files standing in for episodes run straight on, as songs do). */
    private fun asEpisodes(p: ExoPlayer) {
        p.pauseAtEndOfMediaItems = true
        // The player sets it again as its tracks change (as they do once the sound is off).
        p.addListener(object : Player.Listener {
            override fun onTracksChanged(tracks: androidx.media3.common.Tracks) { p.pauseAtEndOfMediaItems = true }
        })
    }

    /** When the player last stopped, as it keeps it for Android to make it again ([PlayerKeep]). */
    private fun stoppedAt(c: ActivityController<PlayerActivity>): Long? {
        val saved = android.os.Bundle()
        c.saveInstanceState(saved)
        return PlayerKeep.restore(saved)?.stoppedAt
    }

    private fun waitFor(what: String, p: ExoPlayer, done: () -> Boolean) {
        val deadline = System.currentTimeMillis() + 10_000
        while (!done()) {
            check(System.currentTimeMillis() < deadline) { "Never $what (state ${p.playbackState}, at ${p.currentPosition} of ${p.duration}, item ${p.currentMediaItemIndex}, ${p.playerError?.errorCodeName})" }
            idle(20)
        }
    }

    private fun idle(ms: Long) {
        val until = System.currentTimeMillis() + ms
        do {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(10))
            Thread.sleep(5)
        } while (System.currentTimeMillis() < until)
    }

    /** Three minutes of silence as a WAV file: something Media3 opens and jumps in with no decoder at all. */
    private fun wav(file: File): File {
        if (file.exists()) return file
        val rate = 8_000
        val data = ByteArray(rate * 2 * 180)
        val header = java.nio.ByteBuffer.allocate(44).order(java.nio.ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray()); putInt(36 + data.size); put("WAVE".toByteArray())
            put("fmt ".toByteArray()); putInt(16); putShort(1); putShort(1); putInt(rate); putInt(rate * 2); putShort(2); putShort(16)
            put("data".toByteArray()); putInt(data.size)
        }.array()
        file.writeBytes(header + data)
        return file
    }
}
