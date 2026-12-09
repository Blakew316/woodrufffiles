package com.woodruff.tvexplorer.nest

import com.woodruff.tvexplorer.nest.CameraStream.Status
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException

/**
 * A camera is live only while its frames come: a connection that's up but sends nothing isn't, a
 * picture that stops says so after 3 s and is made again after 15 s, and a camera that keeps failing
 * waits longer each time until its frames have flowed for a minute (finding 37, 39).
 */
class StreamHealthTest {
    private val answered = 100_000L

    @Test fun aConnectionThatsUpIsntLiveUntilItsFirstFrame() {
        val h = StreamHealth()
        assertEquals(Status.Connecting, h.connecting())
        // Connected (ICE up), no frame yet: still connecting, as long as 20 s.
        assertEquals(Status.Connecting, h.judge(answered + 5_000, answered, firstFrame = 0, lastFrame = 0))
        assertEquals(Status.Connecting, h.judge(answered + FIRST_FRAME_LIMIT_MS - 1, answered, 0, 0))
        // The first frame: live.
        val first = answered + 1_200
        assertEquals(Status.Live, h.judge(first + 10, answered, first, first))
    }

    @Test fun noFirstFrameIn20SecondsDropsTheConnection() {
        val h = StreamHealth()
        assertNull(h.judge(answered + FIRST_FRAME_LIMIT_MS, answered, 0, 0))
    }

    @Test fun aPictureThatStopsHoldsAndSaysSoAfterThreeSeconds() {
        val h = StreamHealth()
        val last = answered + 2_000
        assertEquals(Status.Live, h.judge(last + STALL_AFTER_MS - 1, answered, answered + 500, last))
        // No frame for 3 s: the picture holds, and the trouble dates from its last frame.
        assertEquals(Status.Stalled(last), h.judge(last + STALL_AFTER_MS, answered, answered + 500, last))
        assertEquals(Status.Stalled(last), h.judge(last + DROP_AFTER_MS - 1, answered, answered + 500, last))
    }

    @Test fun andIsDroppedAfterFifteenSeconds() {
        val h = StreamHealth()
        val last = answered + 2_000
        h.judge(last + STALL_AFTER_MS, answered, answered + 500, last)
        assertNull(h.judge(last + DROP_AFTER_MS, answered, answered + 500, last))
    }

    @Test fun framesComingBackMakeItLiveAgainAndEndTheTrouble() {
        val h = StreamHealth()
        val last = answered + 2_000
        assertEquals(Status.Stalled(last), h.judge(last + 5_000, answered, answered + 500, last))
        val again = last + 6_000
        assertEquals(Status.Live, h.judge(again + 100, answered, answered + 500, again))
        // A later stall is a new trouble, from its own last frame.
        assertEquals(Status.Stalled(again), h.judge(again + 4_000, answered, answered + 500, again))
    }

    @Test fun aDropKeepsTheTroubleItCameFrom() {
        val h = StreamHealth()
        val last = answered + 2_000
        h.judge(last + 5_000, answered, answered + 500, last)
        // Dropped after the stall: reconnecting, still since the picture froze.
        assertEquals(Status.Reconnecting(last), h.failed(last + DROP_AFTER_MS))
        assertEquals(Status.Reconnecting(last), h.connecting())
        // The new connection's first frame ends it.
        val first = last + 30_000
        assertEquals(Status.Live, h.judge(first + 50, first - 1_000, first, first))
        assertEquals(Status.Connecting, h.connecting())
    }

    @Test fun aFailureBeforeAnyPictureDatesFromTheFailure() {
        val h = StreamHealth()
        assertEquals(Status.Reconnecting(5_000), h.failed(5_000))
        assertEquals(Status.Reconnecting(5_000), h.failed(20_000))
    }

    @Test fun eachFailureInARowWaitsLongerUpToTwoMinutes() {
        val h = StreamHealth()
        assertEquals(RETRY_STEP_MS, h.pauseMs())
        val pauses = (1..30).map { h.failed(it * 1_000L); h.pauseMs() }
        assertEquals(listOf(5_000L, 10_000L, 15_000L, 20_000L), pauses.take(4))
        assertEquals(RETRY_MAX_MS, pauses.last())
        assertTrue(pauses.zipWithNext().all { (a, b) -> b >= a })
    }

    @Test fun aCameraThatConnectsButNeverSendsAPictureBacksOff() {
        // Each try: Google answers, ICE connects, no frame for 20 s, dropped. Before, the wait reset as
        // soon as Google answered, so such a camera asked for a new stream every ~15 s forever.
        val h = StreamHealth()
        var now = 0L
        val waits = mutableListOf<Long>()
        repeat(6) {
            val answeredAt = now + 1_500
            assertEquals(null, h.judge(answeredAt + FIRST_FRAME_LIMIT_MS, answeredAt, 0, 0))
            h.failed(answeredAt + FIRST_FRAME_LIMIT_MS)
            waits += h.pauseMs()
            now = answeredAt + FIRST_FRAME_LIMIT_MS + h.pauseMs()
        }
        assertEquals(listOf(5_000L, 10_000L, 15_000L, 20_000L, 25_000L, 30_000L), waits)
    }

    @Test fun theWaitShortensOnlyAfterAMinuteOfFrames() {
        val h = StreamHealth()
        repeat(3) { h.failed(1_000L + it) }
        assertEquals(15_000L, h.pauseMs())
        val first = 1_000_000L
        // Frames flowing, judged twice a second for 59 s: not yet.
        var t = first
        while (t < first + HEALTHY_AFTER_MS - 1_000) {
            assertEquals(Status.Live, h.judge(t, first - 1_000, first, t))
            t += 500
        }
        assertEquals(3, h.failures)
        // A minute without a stall: well again.
        while (t <= first + HEALTHY_AFTER_MS) {
            h.judge(t, first - 1_000, first, t)
            t += 500
        }
        assertEquals(0, h.failures)
        assertEquals(RETRY_STEP_MS, h.pauseMs())
    }

    @Test fun aStallStartsTheMinuteAgain() {
        val h = StreamHealth()
        h.failed(500)
        val first = 1_000_000L
        h.judge(first, first - 1_000, first, first)
        // 40 s of frames, then a 4 s stall, then 40 s more: never a minute in one go.
        h.judge(first + 40_000, first - 1_000, first, first + 40_000)
        assertEquals(Status.Stalled(first + 40_000), h.judge(first + 44_000, first - 1_000, first, first + 40_000))
        h.judge(first + 44_500, first - 1_000, first, first + 44_400)
        h.judge(first + 84_400, first - 1_000, first, first + 84_400)
        assertEquals(1, h.failures)
    }

    @Test fun theTroubleAViewShows() {
        assertEquals(0L, troubleSince(Status.Connecting))
        assertEquals(0L, troubleSince(Status.Live))
        assertEquals(7L, troubleSince(Status.Stalled(7)))
        assertEquals(9L, troubleSince(Status.Reconnecting(9)))
    }

    @Test fun onlyARenewalGoogleTurnedDownStopsTheOldSession() {
        assertTrue(stopsOldSession(IOException("Camera error 500")))
        assertTrue(stopsOldSession(IllegalStateException("Camera answer rejected")))
        // "Too many requests": another command would add to it.
        assertFalse(stopsOldSession(RateLimited()))
        // The network: it can't reach Google either, and would only hold up the next try.
        assertFalse(stopsOldSession(SocketTimeoutException()))
        assertFalse(stopsOldSession(UnknownHostException("smartdevicemanagement.googleapis.com")))
        assertFalse(stopsOldSession(IOException("wrapped", java.net.ConnectException())))
    }

    // ---- One stream starting at a time ----------------------------------------------------------

    @Test fun theRestOfTheHouseholdsCommandsCountAgainstTheMinute() {
        val gate = GateTimes()
        // The family's Mac sent six in the last minute (5 s to 30 s ago), as it told this TV at 100 s.
        assertTrue(gate.heard("mac", listOf(5_000L, 10_000, 15_000, 20_000, 25_000, 30_000), 100_000))
        assertEquals(0L, gate.turn(100_000))
        assertEquals(0L, gate.turn(102_000))
        // Eight in the minute, six of them the Mac's: a tile waits until the Mac's oldest is a minute old.
        assertEquals(26_000L, gate.turn(104_000))
        // Who is at the door doesn't wait for room.
        assertEquals(0L, gate.turn(104_000, urgent = true))
        // And a stop isn't sent into a minute the household has half used.
        assertFalse(gate.stopNow(106_000))
        // A minute on, the Mac's are forgotten by themselves: nothing has to say so.
        assertEquals(0L, gate.turn(200_000))
        assertEquals(mapOf("tv" to listOf(0L)), gate.known("tv", 200_000))
    }

    @Test fun whatATvKnowsIsToldAsAgesAndATellingPassedOnLateIsntTaken() {
        val gate = GateTimes()
        assertEquals(emptyMap<String, List<Long>>(), gate.known("tv", 50_000))
        gate.spent(50_000)
        assertTrue(gate.heard("den", listOf(1_000L, 4_000), 51_000))
        // Its own under its own name, the others' under theirs, each as how long ago: clocks differ, ages don't.
        assertEquals(mapOf("tv" to listOf(2_000L), "den" to listOf(5_000L, 2_000L)), gate.known("tv", 52_000))
        // The same telling again (passed on by the hub a moment later), or an older one: nothing new.
        assertFalse(gate.heard("den", listOf(1_300L, 4_300), 51_300))
        assertFalse(gate.heard("den", listOf(9_000L), 52_000))
        // One more command since: taken, and worth passing on.
        assertTrue(gate.heard("den", listOf(200L, 3_200, 6_200), 53_200))
        assertEquals(3, gate.known("tv", 53_200).getValue("den").size)
        // Nonsense isn't counted: ages past the minute or before now, a device with no name, far too many.
        assertFalse(gate.heard("attic", listOf(-5L, 60_000L, 900_000L), 54_000))
        assertFalse(gate.heard(" ", listOf(1_000L), 54_000))
        assertTrue(gate.heard("attic", List(500) { 100L * it }, 54_000))
        assertEquals(20, gate.known("tv", 54_000).getValue("attic").size)
    }

    // ---- The household's count, through the TV the others are linked to ------------------------------

    /** What [hub] told a TV linked to it, what that TV answered, and whether the answer was news to the hub. */
    private class Asked(val told: Map<String, List<Long>>, val answered: Map<String, List<Long>>, val news: Boolean)

    /**
     * The hub asks the TV [id] linked to it at [now], as CommandCount does: it tells what it knows (exchange), the TV
     * counts that and answers (receive), and the hub counts the answer as that TV's own telling.
     */
    private fun ask(hub: GateTimes, id: String, tv: GateTimes, now: Long): Asked {
        val told = hub.known("hub", now, to = id)
        tv.take(id, told, now)
        val answered = tv.known(id, now, has = told)
        return Asked(told, answered, hub.take("hub", answered, now, via = id))
    }

    @Test fun twoTvsLinkedToAnIdleHubHearOfEachOtherThroughIt() {
        val hub = GateTimes()
        val den = GateTimes()
        val attic = GateTimes()
        // The den starts four tiles (100 s to 106 s). The hub and the attic send nothing.
        for (t in listOf(100_000L, 102_000, 104_000, 106_000)) assertEquals(0L, den.turn(t))
        // With nothing of its own to tell, the hub asks anyway: it used to ask only while it knew of a command.
        assertTrue(asksLinked(2))
        assertFalse(asksLinked(0))
        val first = ask(hub, "den", den, 110_000)
        assertEquals(emptyMap<String, List<Long>>(), first.told)
        assertEquals(mapOf("den" to listOf(10_000L, 8_000, 6_000, 4_000)), first.answered)
        assertTrue(first.news)
        // News to the hub: the attic is told a moment later, and has nothing to add.
        val second = ask(hub, "attic", attic, 110_400)
        assertEquals(mapOf("den" to listOf(10_400L, 8_400, 6_400, 4_400)), second.told)
        assertEquals(emptyMap<String, List<Long>>(), second.answered)
        assertFalse(second.news)
        // So the attic's own four fill the minute with the den's, and its fifth waits for the den's oldest to be a
        // minute old. It went straight out, into Google's "too many requests".
        for (t in listOf(110_400L, 112_400, 114_400, 116_400)) assertEquals(0L, attic.turn(t))
        assertEquals(41_600L, attic.turn(118_400))
        // And the den hears of the attic's at the hub's next asking, with nothing of its own sent back to it.
        val third = ask(hub, "attic", attic, 120_000)
        assertTrue(third.news)
        assertEquals(setOf("attic"), third.answered.keys)
        val fourth = ask(hub, "den", den, 120_400)
        assertEquals(setOf("attic"), fourth.told.keys)
        assertEquals(39_600L, den.turn(120_400))
    }

    @Test fun aTvIsntToldItsOwnCommandsNorWhatItSaidItself() {
        val hub = GateTimes()
        val den = GateTimes()
        val attic = GateTimes()
        hub.spent(100_000)
        den.spent(101_000)
        // The family's Mac reached the den, not the hub.
        assertTrue(den.heard("mac", listOf(500L), 101_500))
        val first = ask(hub, "den", den, 102_000)
        // The hub's own, and nothing else. The den answers its own and the Mac's, and not the hub's back.
        assertEquals(mapOf("hub" to listOf(2_000L)), first.told)
        assertEquals(mapOf("den" to listOf(1_000L), "mac" to listOf(1_000L)), first.answered)
        assertTrue(first.news)
        // The attic hears all three; the den, asked again, still only the hub's: not its own, nor the Mac's it told.
        assertEquals(mapOf("hub" to listOf(2_400L), "den" to listOf(1_400L), "mac" to listOf(1_400L)), ask(hub, "attic", attic, 102_400).told)
        assertEquals(mapOf("hub" to listOf(2_400L)), ask(hub, "den", den, 102_400).told)
        // Had the Mac told the hub too, since then, the den hears the newer telling from the hub: it's news to it.
        assertTrue(hub.heard("mac", listOf(100L, 2_500L), 103_000))
        assertEquals(setOf("hub", "mac"), ask(hub, "den", den, 103_000).told.keys)
        assertEquals(2, den.known("den", 103_000).getValue("mac").size)
    }

    @Test fun nothingGoesRoundInCircles() {
        val hub = GateTimes()
        val den = GateTimes()
        val attic = GateTimes()
        den.spent(100_000)
        attic.spent(100_500)
        hub.spent(101_000)
        assertTrue(ask(hub, "den", den, 102_000).news)
        assertTrue(ask(hub, "attic", attic, 102_000).news)
        // Everyone knows everything after one more asking; from then on nothing is news, however often it's asked,
        // and no count grows: one command each, three in the house.
        ask(hub, "den", den, 102_400)
        var t = 102_800L
        repeat(40) {
            assertFalse(ask(hub, "den", den, t).news)
            assertFalse(ask(hub, "attic", attic, t).news)
            t += 400
        }
        for ((id, gate) in listOf("hub" to hub, "den" to den, "attic" to attic)) {
            val known = gate.known(id, t)
            assertEquals(setOf("hub", "den", "attic"), known.keys)
            assertTrue(known.values.all { it.size == 1 })
        }
        // Two TVs that each linked the other ask each other, and settle the same way.
        val a = GateTimes()
        val b = GateTimes()
        a.spent(200_000)
        b.spent(200_500)
        fun round(now: Long): Boolean {
            val toB = a.known("a", now, to = "b")
            b.take("b", toB, now)
            val first = a.take("a", b.known("b", now, has = toB), now, via = "b")
            val toA = b.known("b", now, to = "a")
            a.take("a", toA, now)
            return b.take("b", a.known("a", now, has = toA), now, via = "a") || first
        }
        assertTrue(round(201_000))
        repeat(20) { assertFalse(round(201_400 + 400L * it)) }
        assertEquals(mapOf("a" to listOf(10_000L), "b" to listOf(9_500L)), a.known("a", 210_000))
        // A minute on, all of it is forgotten by itself, and an asking carries nothing.
        val late = ask(hub, "den", den, 170_000)
        assertEquals(emptyMap<String, List<Long>>(), late.told)
        assertEquals(emptyMap<String, List<Long>>(), late.answered)
    }

    // ---- "One at a time" moving on ----------------------------------------------------------------

    @Test fun oneAtATimeMovingOnSendsNoStopAndCountsNone() {
        val gate = GateTimes()
        var roomAsked = 0
        val room = { roomAsked++; gate.stopNow(10_000) }
        // Any other closing stream is told to stop in a quiet minute, and the stop is counted.
        assertTrue(sendsStop("session", asked = true, room = room))
        assertEquals(1, roomAsked)
        assertEquals(mapOf("tv" to listOf(0L)), gate.known("tv", 10_000))
        // "One at a time" moving on: Google isn't told, and the minute isn't even asked (asking counts the stop).
        assertFalse(sendsStop("session", asked = false, room = room))
        assertEquals(1, roomAsked)
        assertEquals(1, gate.known("tv", 10_000).getValue("tv").size)
        // A stream Google never answered has no session to stop.
        assertFalse(sendsStop(null, asked = true, room = room))
        assertEquals(1, roomAsked)
        // And a busy minute holds a stop back, as it did.
        val busy = GateTimes()
        repeat(STOP_ROOM) { busy.spent(10_000) }
        assertFalse(sendsStop("session", asked = true) { busy.stopNow(10_000) })
    }

    @Test fun movingOnIsFromOneCameraToAnother() {
        assertTrue(movedOn("Front door", "Backyard"))
        // The tiles going live, or Home left: what closes then is any other closing stream.
        assertFalse(movedOn(null, "Front door"))
        assertFalse(movedOn("Front door", null))
        assertFalse(movedOn(null, null))
        // One camera only: nothing moved.
        assertFalse(movedOn("Front door", "Front door"))
        // Each move is one command where it was two: half of four live tiles' renewals, one every four minutes each.
        assertEquals(120_000L, ROTATE_EVERY_MS)
    }

    @Test fun startsGoTwoSecondsApart() {
        val gate = GateTimes()
        assertEquals(0L, gate.turn(10_000))
        assertEquals(2_000L, gate.turn(10_000))
        assertEquals(500L, gate.turn(11_500))
        assertEquals(0L, gate.turn(12_000))
    }

    @Test fun afterTooManyRequestsEveryCameraWaitsAMinuteAndTwoFromTheThirdTimeRunning() {
        assertEquals(listOf(60_000L, 60_000L, 120_000L, 120_000L, 120_000L), (1..5).map(::cooldownMs))
        val gate = GateTimes()
        gate.limited(10_000)
        assertEquals(60_000L, gate.turn(10_000))
        assertEquals(60_000L, gate.coolingMs(10_000))
        assertEquals(1_000L, gate.turn(69_000))
        assertEquals(0L, gate.turn(70_000))
        assertEquals(0L, gate.coolingMs(70_000))
    }

    @Test fun aStartThatWaitedIsAskedAgainSoOneRefusedMeanwhileHoldsIt() {
        val gate = GateTimes()
        assertEquals(0L, gate.turn(10_000))
        // The second start waits its 2 s; meanwhile the first comes back "too many requests".
        assertEquals(2_000L, gate.turn(10_000))
        gate.limited(11_000)
        // Asked again after its wait, it holds for the cooldown: it used to go through, be refused too, and double it.
        assertEquals(59_000L, gate.turn(12_000))
        assertEquals(0L, gate.turn(71_000))
    }

    @Test fun aStartThatGetsThroughAfterACooldownForgivesOneRefusal() {
        val gate = GateTimes()
        gate.limited(0); gate.limited(1_000); gate.limited(2_000)
        assertEquals(120_000L, gate.coolingMs(2_000))
        assertEquals(0L, gate.turn(122_000))
        // Each cooldown that ends forgives one refusal, once: two are left, so the next is the third again.
        gate.limited(123_000)
        assertEquals(120_000L, gate.coolingMs(123_000))
        assertEquals(0L, gate.turn(243_000))
        assertEquals(0L, gate.turn(245_000))
        gate.limited(246_000)
        assertEquals(120_000L, gate.coolingMs(246_000))
    }

    @Test fun theDoorbellsViewRefusedOnceIsAskedAgainAfterFifteenSecondsThenTheMinute() {
        assertEquals(listOf(15_000L, 60_000L, 120_000L), (1..3).map { cooldownMs(it, ring = true) })
        val gate = GateTimes()
        gate.limited(10_000, ring = true)
        assertEquals(15_000L, gate.turn(10_000))
        assertEquals(0L, gate.turn(25_000))
        // Refused again straight after: one was forgiven as it got its turn, so this is the first again, once.
        gate.limited(26_000, ring = true)
        assertEquals(15_000L, gate.coolingMs(26_000))
        gate.limited(27_000, ring = true)
        assertEquals(60_000L, gate.coolingMs(27_000))
    }

    @Test fun aTilesStartWaitsForRoomInABusyMinuteButTheDoorbellsViewDoesNot() {
        val gate = GateTimes()
        // Eight starts, two seconds apart: the minute is full.
        (0 until MINUTE_BUDGET).forEach { assertEquals(0L, gate.turn(10_000L + it * START_GAP_MS)) }
        val after = 10_000L + MINUTE_BUDGET * START_GAP_MS
        // A ninth tile waits until the first of them is a minute old; the doorbell's own view goes now.
        assertEquals(10_000L + 60_000L - after, gate.turn(after))
        assertEquals(0L, gate.turn(after, urgent = true))
        // That one is counted too: the tile now waits for the second start to be a minute old.
        assertEquals(12_000L + 60_000L - 70_000L, gate.turn(70_000L))
        assertEquals(0L, gate.turn(72_000L))
    }

    @Test fun renewalsAndStopsCountAgainstTheMinute() {
        val gate = GateTimes()
        (0 until MINUTE_BUDGET - 1).forEach { gate.spent(1_000L + it) }
        assertEquals(0L, gate.turn(5_000L))
        assertEquals(1_000L + 60_000L - 7_000L, gate.turn(7_000L))
        // A minute on, there's room again.
        assertEquals(0L, gate.turn(70_000L))
    }

    @Test fun aStopIsSentOnlyWhileTheMinuteIsQuiet() {
        val gate = GateTimes()
        // Six tiles closing after a quiet while: four stops go, the other two sessions end by themselves.
        assertEquals(listOf(true, true, true, true, false, false), (0 until 6).map { gate.stopNow(100_000L + it) })
        // So coming straight back, four tiles start without waiting for room.
        (0 until 4).forEach { assertEquals(0L, gate.turn(110_000L + it * START_GAP_MS)) }
        // Just after six starts, a stop isn't sent at all.
        val busy = GateTimes()
        (0 until 6).forEach { busy.turn(10_000L + it * START_GAP_MS) }
        assertEquals(false, busy.stopNow(30_000L))
        assertEquals(true, busy.stopNow(10_000L + 2 * START_GAP_MS + 60_000L))
    }

    @Test fun oneAtATimeMovesOnBeforeARenewalIsDue() {
        // A stream is renewed four minutes in: a tile that moves on every two never renews.
        assertTrue(ROTATE_EVERY_MS < 4 * 60_000L)
        assertTrue(ROTATE_EVERY_MS >= 2 * 60_000L)
    }

    @Test fun theScreensStreamsStayUnderTheDoorbellsViewAndOnlyThere() {
        assertEquals(CameraStreams.LINGER_MS, releaseLingerMs(linger = true, underRingView = false))
        assertEquals(0L, releaseLingerMs(linger = false, underRingView = false))
        // The screen under the view stopped: its streams stay past the view's own 2 minutes, for Back.
        assertEquals(CameraStreams.RING_HOLD_MS, releaseLingerMs(linger = false, underRingView = true))
        assertTrue(CameraStreams.RING_HOLD_MS > com.woodruff.tvexplorer.player.DoorbellActivity.AUTO_CLOSE_MS)
        // A camera the view itself moved on from keeps the usual moment, not the hold.
        assertEquals(CameraStreams.LINGER_MS, releaseLingerMs(linger = true, underRingView = true))
    }

    @Test fun anExtendGoogleCantTakeJustNowIsAskedAgainTwiceBeforeThePictureIsDropped() {
        assertEquals(20_000L, extendRetryMs(1))
        assertEquals(20_000L, extendRetryMs(2))
        assertNull(extendRetryMs(3))
        assertNull(extendRetryMs(0))
    }
}
