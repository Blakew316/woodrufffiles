package com.woodruff.tvexplorer.nest

import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * What Google's doorbell messages say (Google's own examples, from the Device Access guide for
 * battery doorbells), how a TV's own subscription is made, and the saved camera list. Robolectric
 * for org.json.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class DoorbellEventsTest {
    private val door = "enterprises/project-id/devices/device-id"

    private fun message(timestamp: String, events: String) = """
        {"eventId":"0120ecc7-3b57-4eb4-9941-91609f189fb4","timestamp":"$timestamp",
         "resourceUpdate":{"name":"$door","events":{$events}},
         "userId":"AVPHwEuBfnPOnTqzVFT4IONX2Qqhu9EJ4ubO-bNnQ-yi","eventThreadId":"d67cd3f7","eventThreadState":"STARTED",
         "resourceGroup":["$door"]}
    """.trimIndent()

    private val chime = """"sdm.devices.events.DoorbellChime.Chime":{"eventSessionId":"CjY5Y3VKaTZwR3o4Y19YbTVfMF","eventId":"n:1"}"""
    private val clip = """"sdm.devices.events.CameraClipPreview.ClipPreview":{"eventSessionId":"CjY5Y3VKaTZwR3o4Y19YbTVfMF","previewUrl":"https://previewurl.example/abc"}"""
    private val person = """"sdm.devices.events.CameraPerson.Person":{"eventSessionId":"CjY5Y3VKaTZwR3o4Y19YbTVfMF","eventId":"n:2"}"""
    private val motion = """"sdm.devices.events.CameraMotion.Motion":{"eventSessionId":"CjY5Y3VKaTZwR3o4Y19YbTVfMF","eventId":"n:3"}"""

    @Test fun aPressIsADoorbellEventOfItsVisit() {
        val events = cameraEvents(message("2026-10-26T19:42:05.000Z", chime))
        // With its own id, which the family's Mac names its picture of it by.
        assertEquals(listOf(CameraEvent(door, "doorbell", "CjY5Y3VKaTZwR3o4Y19YbTVfMF", 1_793_043_725_000L, event = "n:1")), events)
    }

    @Test fun theDoorbellsFollowUpIsTheSameVisitAndRingsOnce() {
        val first = cameraEvents(message("2026-10-26T19:42:01Z", chime)).single()
        // 44 s later: the press again, with its clip preview, same visit (past the 30 s pause).
        val second = cameraEvents(message("2026-10-26T19:42:45Z", "$chime,$clip"))
        assertEquals(listOf("doorbell"), second.map { it.kind }) // the clip itself isn't an alert
        val visits = Visits()
        assertTrue(visits.admit(first.camera, first.session, first.kind))
        assertFalse(visits.admit(second.single().camera, second.single().session, second.single().kind))
    }

    @Test fun eachEventInAMessageIsReadThePressFirstAndItShowsThePressAlone() {
        val events = cameraEvents(message("2026-10-26T19:42:05Z", "$person,$chime"))
        assertEquals(listOf("doorbell", "person"), events.map { it.kind })
        assertEquals(listOf("n:1", "n:2"), events.map { it.event })
        // The person seen with the press doesn't pop up a card of its own.
        assertEquals("n:1", messageAlert(events) { true }?.event)
    }

    @Test fun aPersonAndMotionInOneMessageShowPersonSeenOnce() {
        val events = cameraEvents(message("2026-10-26T19:42:05Z", "$motion,$person"))
        assertEquals(listOf("person", "motion"), events.map { it.kind })
        // With motion alerts on: "Person seen", and no "Motion seen" over it.
        assertEquals("person", messageAlert(events) { true }?.kind)
        // With person alerts off: the motion.
        assertEquals("motion", messageAlert(events) { it == "motion" }?.kind)
    }

    @Test fun anythingElseIsNoAlert() {
        assertTrue(cameraEvents(message("2026-10-26T19:42:05Z", clip)).isEmpty())
        assertTrue(cameraEvents("""{"relationUpdate":{"type":"CREATED"}}""").isEmpty())
        assertTrue(cameraEvents("not json").isEmpty())
        // A message without a visit (older devices): still an event, with no visit to group it by.
        val bare = cameraEvents(message("2026-10-26T19:42:05Z", """"sdm.devices.events.CameraMotion.Motion":{}"""))
        assertEquals(listOf(CameraEvent(door, "motion", null, 1_793_043_725_000L)), bare)
    }

    // ---- One pull's messages --------------------------------------------------------------------

    private fun pulled(vararg ids: String) = JSONArray().apply {
        ids.forEach { put(JSONObject().put("ackId", "ack-$it").put("message", JSONObject().put("messageId", it))) }
    }

    @Test fun everyMessageIsShownBeforeAnyIsAcknowledged() = runBlocking {
        val did = mutableListOf<String>()
        eachMessage(pulled("a", "b"), show = { did += "show " + it.getString("messageId") }, acknowledge = { did += "ack $it" })
        assertEquals(listOf("show a", "show b", "ack [\"ack-a\",\"ack-b\"]"), did)
    }

    @Test fun oneMessageGoingWrongDoesntKeepTheRestFromShowingAndIsStillAcknowledged() = runBlocking {
        val shown = mutableListOf<String>()
        val failed = mutableListOf<String>()
        var acks = JSONArray()
        eachMessage(
            pulled("a", "bad", "c"),
            show = {
                if (it.getString("messageId") == "bad") error("unreadable")
                shown += it.getString("messageId")
            },
            acknowledge = { acks = it },
            failed = { failed += it },
        )
        assertEquals(listOf("a", "c"), shown)
        assertEquals(3, acks.length())
        assertEquals(1, failed.size)
    }

    @Test fun anAcknowledgementThatFailsIsLeftForGoogleToSendAgain() = runBlocking {
        val shown = mutableListOf<String>()
        val failed = mutableListOf<String>()
        eachMessage(pulled("a"), show = { shown += it.getString("messageId") }, acknowledge = { error("no network") }, failed = { failed += it })
        assertEquals(listOf("a"), shown)
        assertEquals(listOf("acknowledge: no network"), failed)
    }

    // ---- One pull's messages, from Google's words to the card and the acknowledgement (showPulled) ----
    // Nothing here is Doorbell's own: what was seen is this test's SeenMessages, the clocks are numbers, and showing,
    // keeping and acknowledging are lists. No settings, so no test changes what another finds.

    /** 2026-10-26T19:42:05Z, when the sample press happened by Google's clock. */
    private val pressed = 1_793_043_725_000L
    private val press get() = message("2026-10-26T19:42:05.000Z", chime)

    /** A message as a pull hands it over: Google's event [json] as its base64 "data", with its id and its ackId. */
    private fun received(id: String, json: String) = JSONObject()
        .put("ackId", "ack-$id")
        .put("message", JSONObject().put("messageId", id).put("data", java.util.Base64.getEncoder().encodeToString(json.toByteArray())))

    /**
     * [messages] pulled by a TV that began listening [listenedMs] before Google answered at [google]; what it did, in
     * order: "show <kind> <event id> late=<…>", "kept" (the message's id written down), "ack <ackIds>".
     */
    private fun pull(
        messages: JSONArray, google: Long, listenedMs: Long, seen: SeenMessages = SeenMessages(), wanted: (String) -> Boolean = { true },
    ): List<String> = runBlocking {
        val did = mutableListOf<String>()
        showPulled(
            messages,
            google = google,
            listenedMs = listenedMs,
            tvNow = google,
            firstHandling = { seen.add(it, google) },
            wanted = wanted,
            show = { event, late -> did += "show ${event.kind} ${event.event} late=$late" },
            kept = { did += "kept" },
            acknowledge = { did += "ack $it" },
            failed = { did += "failed $it" },
        )
        did
    }

    @Test fun oneOfGooglesMessagesGivesOneCardShownBeforeItIsAcknowledged() {
        // Google's own sample press, two seconds old, on a TV that has listened ten minutes.
        val did = pull(JSONArray().put(received("m1", press)), google = pressed + 2_000, listenedMs = 10 * 60_000L)
        assertEquals(listOf("show doorbell n:1 late=false", "kept", "ack [\"ack-m1\"]"), did)
    }

    @Test fun theCardIsTheMessagesOwnEvent() = runBlocking {
        val shown = mutableListOf<CameraEvent>()
        showPulled(
            JSONArray().put(received("m1", press)), google = pressed + 2_000, listenedMs = 10 * 60_000L, tvNow = pressed + 2_000,
            firstHandling = { true }, wanted = { true }, show = { event, _ -> shown += event }, kept = {}, acknowledge = {},
        )
        assertEquals(listOf(CameraEvent(door, "doorbell", "CjY5Y3VKaTZwR3o4Y19YbTVfMF", pressed, event = "n:1")), shown)
    }

    @Test fun aMessageFrom91SecondsBeforeTheTvBeganListeningGivesNoCardAndIsStillAcknowledged() {
        // The TV began listening as Google answered (it just woke), 91 s after the press: a backlog. No card; its
        // id is written down and it is acknowledged all the same, so Google doesn't send it again.
        assertEquals(listOf("kept", "ack [\"ack-m1\"]"), pull(JSONArray().put(received("m1", press)), google = pressed + 91_000, listenedMs = 0))
        // At 90 s it still shows.
        assertEquals(
            listOf("show doorbell n:1 late=false", "kept", "ack [\"ack-m1\"]"),
            pull(JSONArray().put(received("m1", press)), google = pressed + 90_000, listenedMs = 0),
        )
        // And 91 s late on a TV that was listening all along is no backlog: it shows.
        assertEquals(
            listOf("show doorbell n:1 late=false", "kept", "ack [\"ack-m1\"]"),
            pull(JSONArray().put(received("m1", press)), google = pressed + 91_000, listenedMs = 10 * 60_000L),
        )
    }

    @Test fun aMessageAlreadySeenGivesNoSecondCard() {
        val seen = SeenMessages()
        val first = pull(JSONArray().put(received("m1", press)), google = pressed + 2_000, listenedMs = 10 * 60_000L, seen = seen)
        assertEquals(listOf("show doorbell n:1 late=false", "kept", "ack [\"ack-m1\"]"), first)
        // Google sends it again (its acknowledgement was lost): no card, nothing new to write down, acknowledged again.
        val again = pull(JSONArray().put(received("m1", press)), google = pressed + 12_000, listenedMs = 10 * 60_000L, seen = seen)
        assertEquals(listOf("ack [\"ack-m1\"]"), again)
        // Twice in one pull: one card, both acknowledged.
        val twice = pull(JSONArray().put(received("m2", press)).put(received("m2", press)), google = pressed + 2_000, listenedMs = 10 * 60_000L, seen = seen)
        assertEquals(listOf("show doorbell n:1 late=false", "kept", "ack [\"ack-m2\",\"ack-m2\"]"), twice)
    }

    @Test fun whatTheFamilyTurnedOffAndWhatGoogleDeliveredLateAreToldToTheCard() {
        // A person seen, with person alerts off: no card, written down and acknowledged.
        val seenPerson = JSONArray().put(received("m1", message("2026-10-26T19:42:05.000Z", person)))
        assertEquals(listOf("kept", "ack [\"ack-m1\"]"), pull(seenPerson, google = pressed + 2_000, listenedMs = 10 * 60_000L, wanted = { it != "person" }))
        // Delivered over two minutes after it happened, to a TV that was listening: the card is told it's late.
        assertEquals(
            listOf("show doorbell n:1 late=true", "kept", "ack [\"ack-m1\"]"),
            pull(JSONArray().put(received("m1", press)), google = pressed + 121_000, listenedMs = 10 * 60_000L),
        )
        // What isn't Google's JSON at all gives no card and is acknowledged.
        val junk = JSONArray().put(JSONObject().put("ackId", "ack-m1").put("message", JSONObject().put("messageId", "m1").put("data", "!!")))
        assertEquals(listOf("kept", "ack [\"ack-m1\"]"), pull(junk, google = pressed + 2_000, listenedMs = 10 * 60_000L))
    }

    @Test fun aTvsOwnSubscriptionKeepsTenMinutesAndGoesAfterAWeekUnused() {
        val body = ownSubscriptionBody("projects/home-123/topics/doorbell")
        assertEquals("projects/home-123/topics/doorbell", body.getString("topic"))
        assertEquals(10, body.getInt("ackDeadlineSeconds"))
        assertEquals("600s", body.getString("messageRetentionDuration"))
        // A week: at a day, a TV in standby over a day came back to "not found" and lost what rang as it made another.
        assertEquals("604800s", body.getJSONObject("expirationPolicy").getString("ttl"))
        assertEquals("woodruff-family-tv", body.getJSONObject("labels").getString("made-by"))
    }

    @Test fun theCameraListComesBackAsItWasSaved() {
        val cams = listOf(
            Camera("enterprises/p/devices/1", "Front Door", "Entryway", webRtc = true, doorbell = true),
            Camera("enterprises/p/devices/2", "Backyard", null, webRtc = true, doorbell = false),
            Camera("enterprises/p/devices/3", "Garage", "Garage", webRtc = false, doorbell = false),
        )
        assertEquals(cams, camerasFromJson(camerasToJson(cams)))
        assertEquals(emptyList<Camera>(), camerasFromJson(camerasToJson(emptyList())))
    }

    @Test fun anUnreadableSavedListIsNoList() {
        assertTrue(camerasFromJson(null).isEmpty())
        assertTrue(camerasFromJson("{").isEmpty())
        // An entry without a name is left out; the rest stay.
        val one = camerasFromJson("""[{"label":"Ghost"},{"name":"enterprises/p/devices/9","label":"Porch","webRtc":true}]""")
        assertEquals(listOf(Camera("enterprises/p/devices/9", "Porch", null, webRtc = true, doorbell = false)), one)
    }
}
