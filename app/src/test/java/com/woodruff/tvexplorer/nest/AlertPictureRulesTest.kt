package com.woodruff.tvexplorer.nest

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Which camera alert a picture from the family's Mac is for (its visit, else its event, else its camera
 * within 2 minutes), which of several a card shows, how many are kept and for how long, and the size
 * a picture is drawn at on a card.
 */
class AlertPictureRulesTest {
    private val door = "enterprises/p/devices/front-door"
    private val yard = "enterprises/p/devices/backyard"
    private val t = 1_800_000_000_000L

    private fun alert(camera: String = door, kind: String = "doorbell", session: String? = "visit-1", event: String? = "e-1", at: Long = t) =
        cameraAlert(camera, kind, session, event, at)

    private fun shelved(picture: CameraAlert, cropped: Boolean = true, got: Long = 0L) = Shelved(picture, cropped, got, picture.event ?: "")

    // ---- Which alert a picture is for ---------------------------------------------------------------

    @Test fun aPictureOfTheSameVisitIsTheAlertsWhicheverEventItWasTakenFor() {
        // The doorbell rang; the Mac's close-up is of the person seen in the same visit.
        val ring = alert(event = "e-press")
        assertTrue(pictureFits(alert(kind = "person", event = "e-person"), ring))
        assertTrue(pictureFits(alert(event = "e-press"), ring))
    }

    @Test fun anotherVisitOnTheSameCameraIsSomeoneElse() {
        val first = alert(session = "visit-1", event = "e-1")
        assertFalse(pictureFits(alert(session = "visit-2", event = "e-2"), first))
        // Even at the same moment, and with no event to tell them apart.
        assertFalse(pictureFits(alert(session = "visit-2", event = null), alert(session = "visit-1", event = null)))
    }

    @Test fun withoutAVisitTheEventDecides() {
        // An older camera that doesn't say which visit: its press and the person seen are two events.
        val press = alert(session = null, event = "e-press")
        assertTrue(pictureFits(alert(session = null, event = "e-press"), press))
        assertFalse(pictureFits(alert(session = null, kind = "person", event = "e-person"), press))
        // A picture that doesn't say the visit still fits by its event.
        assertTrue(pictureFits(alert(session = null, event = "e-1"), alert(session = "visit-1", event = "e-1")))
    }

    @Test fun anAlertThatNamesNeitherTakesItsCamerasPictureFromWithinTwoMinutes() {
        // Passed on by a TV too old to say its visit or event.
        val relayed = alert(session = null, event = null)
        assertTrue(pictureFits(alert(at = t + 119_000), relayed))
        assertTrue(pictureFits(alert(at = t - 120_000), relayed))
        assertFalse(pictureFits(alert(at = t + 121_000), relayed))
        assertFalse(pictureFits(alert(camera = yard), relayed))
    }

    @Test fun aPictureThatNamesNothingNeverFitsAnAlertThatNamesItsVisit() {
        // A vehicle the Mac saw itself: no visit or event of Google's, on the camera that just saw a person.
        val vehicle = alert(kind = "vehicle", session = null, event = null)
        assertFalse(pictureFits(vehicle, alert(kind = "person")))
        assertFalse(pictureFits(vehicle, alert(kind = "person", session = null)))
    }

    @Test fun blankIdsAreNone() {
        val blank = cameraAlert(" $door ", "person", " ", "", t)
        assertEquals(CameraAlert(door, "person", null, null, t), blank)
        // So it's matched by its camera and time, as one that names neither.
        assertTrue(pictureFits(alert(at = t + 30_000), blank))
    }

    // ---- Which of several a card shows --------------------------------------------------------------

    @Test fun theAlertsOwnEventsPictureComesFirstThenItsKind() {
        val ring = alert(event = "e-press")
        val person = shelved(alert(kind = "person", event = "e-person"), got = 2)
        val press = shelved(alert(kind = "doorbell", event = "e-press"), cropped = false, got = 1)
        assertSame(press, bestPicture(ring, listOf(person, press)))
        // Without its own event's, one of its kind.
        val motion = shelved(alert(kind = "motion", event = "e-motion"), got = 3)
        val bell = shelved(alert(kind = "doorbell", event = "e-other-press"), cropped = false, got = 1)
        assertSame(bell, bestPicture(alert(event = "e-none"), listOf(motion, bell)))
    }

    @Test fun thenACloseUpThenTheNearestInTimeThenTheNewest() {
        val relayed = alert(kind = "person", session = null, event = null)
        val whole = shelved(alert(kind = "person", at = t + 5_000), cropped = false)
        val close = shelved(alert(kind = "person", at = t + 60_000), cropped = true)
        assertSame(close, bestPicture(relayed, listOf(whole, close)))
        val far = shelved(alert(kind = "person", at = t + 60_000))
        val near = shelved(alert(kind = "person", at = t - 5_000))
        assertSame(near, bestPicture(relayed, listOf(far, near)))
        val older = shelved(alert(kind = "person"), got = 1)
        val newer = shelved(alert(kind = "person"), got = 2)
        assertSame(newer, bestPicture(relayed, listOf(older, newer)))
    }

    @Test fun noPictureFitsNoAlert() {
        assertNull(bestPicture(alert(session = "visit-9", event = "e-9"), listOf(shelved(alert()))))
        assertNull(bestPicture(alert(), emptyList<Shelved<String>>()))
    }

    // ---- How many are kept, and for how long --------------------------------------------------------

    @Test fun aPictureThatCameFirstWaitsThreeMinutesForItsAlert() {
        val shelf = PictureShelf<String>()
        shelf.add(Shelved(alert(), true, 1_000L, "close-up"), 1_000L)
        assertEquals("close-up", shelf.find(alert(), 1_000L + 180_000)?.picture)
        assertNull(shelf.find(alert(), 1_000L + 180_001))
        assertEquals(0, shelf.count(1_000L + 180_001))
    }

    @Test fun aPictureThatComesTwiceIsKeptOnce() {
        // From the family's Mac, and passed on by a linked TV a moment later: the same event.
        val shelf = PictureShelf<String>()
        assertTrue(shelf.add(Shelved(alert(), true, 1_000L, "from the Mac"), 1_000L))
        assertFalse(shelf.add(Shelved(alert(), true, 1_100L, "passed on"), 1_100L))
        assertEquals("from the Mac", shelf.find(alert(), 1_100L)?.picture)
        // Another event of the same visit is a picture of its own.
        assertTrue(shelf.add(Shelved(alert(kind = "person", event = "e-2"), true, 1_200L, "the person"), 1_200L))
        assertEquals(2, shelf.count(1_200L))
    }

    @Test fun aBetterPictureOfTheSameEventTakesTheFirstOnesPlace() {
        // The Mac's first picture (the camera's whole view), then its close-up of the same event: a higher rank.
        val shelf = PictureShelf<String>()
        assertTrue(shelf.add(Shelved(alert(), false, 1_000L, "whole view", rank = 2), 1_000L))
        assertTrue(shelf.add(Shelved(alert(), true, 4_000L, "close-up", rank = 5), 4_000L))
        assertEquals("close-up", shelf.find(alert(), 4_000L)?.picture)
        assertEquals(1, shelf.count(4_000L))
        // A worse one after it (out of order, or passed on by a linked TV) changes nothing.
        assertFalse(shelf.add(Shelved(alert(), false, 4_500L, "whole view again", rank = 2), 4_500L))
        assertFalse(shelf.add(Shelved(alert(), true, 4_600L, "close-up passed on", rank = 5), 4_600L))
        assertEquals("close-up", shelf.find(alert(), 4_600L)?.picture)
    }

    @Test fun aCardWithoutAPictureTakesTheOneThatFits() {
        val card = alert()
        assertTrue(cardTakes(card, null, 0, Shelved(alert(), true, 0L, "p")))
        assertFalse(cardTakes(card, null, 0, Shelved(alert(camera = yard, session = "visit-2", event = "e-2"), true, 0L, "p")))
    }

    @Test fun aCardWithAPictureTakesOnlyABetterOneOfTheSameEvent() {
        val card = alert()
        // Showing the first picture of its event, at rank 2: the close-up (5) replaces it; the same again doesn't.
        assertTrue(cardTakes(card, alert(), 2, Shelved(alert(), true, 0L, "p", rank = 5)))
        assertFalse(cardTakes(card, alert(), 2, Shelved(alert(), false, 0L, "p", rank = 2)))
        assertFalse(cardTakes(card, alert(), 5, Shelved(alert(), false, 0L, "p", rank = 2)))
    }

    @Test fun aCardShowingAnotherEventsPictureTakesItsOwnEventsWhenItComes() {
        // The ring's card went up with the picture of the person seen a moment before (the same visit); the
        // picture of the press itself then comes.
        val ring = alert(event = "e-press")
        val person = alert(kind = "person", event = "e-person")
        assertTrue(cardTakes(ring, person, 9, Shelved(alert(event = "e-press"), false, 0L, "p", rank = 0)))
        // Another picture of the visit that is neither's: no.
        assertFalse(cardTakes(ring, person, 0, Shelved(alert(kind = "motion", event = "e-motion"), true, 0L, "p", rank = 9)))
        // Showing its own event's already: only a better one.
        assertFalse(cardTakes(ring, ring, 3, Shelved(person, true, 0L, "p", rank = 9)))
    }

    @Test fun picturesAreOneByTheirEventElseTheirVisitAndCameraElseTheirCameraKindAndMoment() {
        assertTrue(samePicture(alert(), alert(kind = "person", at = t + 5_000)))
        assertFalse(samePicture(alert(), alert(event = "e-2")))
        assertFalse(samePicture(alert(), alert(event = null)))
        // Neither says its event: the visit, on the same camera.
        assertTrue(samePicture(alert(event = null), alert(event = null, kind = "person")))
        assertFalse(samePicture(alert(event = null), alert(event = null, camera = yard)))
        assertFalse(samePicture(alert(event = null), alert(event = null, session = "visit-2")))
        // Neither says either (a vehicle the Mac saw itself): its camera, kind and moment.
        val vehicle = alert(kind = "vehicle", session = null, event = null)
        assertTrue(samePicture(vehicle, alert(kind = "vehicle", session = null, event = null)))
        assertFalse(samePicture(vehicle, alert(kind = "vehicle", session = null, event = null, at = t + 1)))
        assertFalse(samePicture(vehicle, alert(kind = "person", session = null, event = null)))
    }

    @Test fun atMostTenWaitTheOldestGoingFirst() {
        val shelf = PictureShelf<String>()
        for (i in 0 until 11) shelf.add(Shelved(alert(session = "visit-$i", event = "e-$i"), true, i.toLong(), "picture $i"), i.toLong())
        assertEquals(10, shelf.count(11L))
        assertNull(shelf.find(alert(session = "visit-0", event = "e-0"), 11L))
        assertEquals("picture 1", shelf.find(alert(session = "visit-1", event = "e-1"), 11L)?.picture)
        assertEquals("picture 10", shelf.find(alert(session = "visit-10", event = "e-10"), 11L)?.picture)
    }

    // ---- In the doorbell's view while its camera connects -------------------------------------------

    @Test fun onlyAPictureOfThisMomentStandsInTheDoorbellsView() {
        // Taken as the alert happened, come a few seconds ago: shown.
        assertTrue(stillOfTheVisit(taken = t + 2_000, alertAt = t, cameAgoMs = 4_000))
        assertTrue(stillOfTheVisit(taken = t - 30_000, alertAt = t, cameAgoMs = 0))
        // The camera's kept still from minutes before the alert: it could be taken for the visitor.
        assertFalse(stillOfTheVisit(taken = t - 31_000, alertAt = t, cameAgoMs = 4_000))
        assertFalse(stillOfTheVisit(taken = t - 9 * 60_000, alertAt = t, cameAgoMs = 4_000))
        // A Mac too old to say when it was taken: not shown.
        assertFalse(stillOfTheVisit(taken = 0, alertAt = t, cameAgoMs = 4_000))
        // An alert from over a minute ago isn't this ring.
        assertTrue(stillOfTheVisit(taken = t, alertAt = t, cameAgoMs = 60_000))
        assertFalse(stillOfTheVisit(taken = t, alertAt = t, cameAgoMs = 60_001))
    }

    // ---- Its size on a card -------------------------------------------------------------------------

    @Test fun aPictureIsAsWideAsItIsAtItsCardsHeightSquareTo16By9() {
        val h = 240 // 120 dp on a 1080p screen
        assertEquals(PictureSize(427, 240), pictureBox(720, 405, h)) // a camera's whole picture
        assertEquals(PictureSize(320, 240), pictureBox(720, 540, h)) // a close-up, 4:3
        assertEquals(PictureSize(240, 240), pictureBox(540, 540, h)) // a square close-up
        assertEquals(PictureSize(240, 240), pictureBox(405, 720, h)) // narrower than square: square
        assertEquals(PictureSize(427, 240), pictureBox(1000, 300, h)) // wider than 16:9: 16:9
    }

    @Test fun onlyAPictureNarrowerThanSquareOrWiderThan16By9IsCut() {
        assertEquals(PictureSize(720, 405), pictureCrop(720, 405))
        assertEquals(PictureSize(720, 540), pictureCrop(720, 540))
        assertEquals(PictureSize(405, 405), pictureCrop(405, 720))
        assertEquals(PictureSize(533, 300), pictureCrop(1000, 300))
    }

    @Test fun aPictureIsDecodedAtNoLessThanItsCardsSize() {
        assertEquals(4, pictureSample(720, 160)) // 180 px high, drawn at 160
        assertEquals(2, pictureSample(405, 160))
        assertEquals(1, pictureSample(300, 160))
        assertEquals(1, pictureSample(100, 160))
    }

    @Test fun aVehiclesPictureIsItsAlertWhereAlertsAreOn() {
        val at = 1_796_800_000_000L
        // A card where this TV shows camera alerts, as soon as the picture comes and up to two minutes after.
        assertEquals(VehicleCard.SHOWN, vehicleCard(alertsOn = true, at = at, now = at + 3_000))
        assertEquals(VehicleCard.SHOWN, vehicleCard(alertsOn = true, at = at, now = at + LATE_ALERT_MS))
        // Later (the Mac catching up after it was out of reach): kept in Notifications, not announced.
        assertEquals(VehicleCard.KEPT, vehicleCard(alertsOn = true, at = at, now = at + LATE_ALERT_MS + 1))
        // One that doesn't say when, or a TV whose clock is behind the Mac's: it happened now.
        assertEquals(VehicleCard.SHOWN, vehicleCard(alertsOn = true, at = 0, now = at))
        assertEquals(VehicleCard.SHOWN, vehicleCard(alertsOn = true, at = at, now = at - 40_000))
        // A TV with camera alerts off shows none for a vehicle either.
        assertEquals(VehicleCard.NONE, vehicleCard(alertsOn = false, at = at, now = at))
    }
}
