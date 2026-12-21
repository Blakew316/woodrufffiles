package com.woodruff.tvexplorer.nest

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Color
import android.os.Looper
import android.util.Base64
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.woodruff.tvexplorer.notify.NoticeLook
import com.woodruff.tvexplorer.notify.NoticeSource
import com.woodruff.tvexplorer.notify.Notices
import com.woodruff.tvexplorer.server.CompanionRoutes
import com.woodruff.tvexplorer.server.answerFor
import com.woodruff.tvexplorer.server.bodyText
import com.woodruff.tvexplorer.server.phoneRequest
import fi.iki.elonen.NanoHTTPD
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.ByteArrayOutputStream
import java.util.Random
import java.util.UUID

/**
 * A camera alert's picture from the family's Mac (POST /api/camera-picture): taken at once, a body that
 * isn't one turned down, the picture decoded to its card's size and rounded, and the card of its alert
 * showing it, whether the picture came first or the card did. Real pictures (native graphics) on a
 * 1080p TV (xhdpi: a card's picture is 240 px high).
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w960dp-h540dp-land-television-xhdpi")
class AlertPicturesTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val routes = CompanionRoutes(app)
    private val at = 1_800_000_000_000L

    // Woodruff's main screen in front: its banner is the card these pictures go to.
    @org.junit.Before fun woodruffInFront() { com.woodruff.tvexplorer.notify.AppVisibility.foreground = true }
    @org.junit.After fun asItWas() { com.woodruff.tvexplorer.notify.AppVisibility.foreground = false }

    /** A camera no other test has used. */
    private fun camera() = "enterprises/p/devices/${UUID.randomUUID()}"

    /** A camera's picture as the Mac sends it: [width] × [height], speckled (so it's well over 64 KB as a JPEG). */
    private fun jpeg(width: Int = 720, height: Int = 405): ByteArray {
        val rnd = Random(7)
        val pixels = IntArray(width * height) { Color.rgb(rnd.nextInt(256), rnd.nextInt(256), rnd.nextInt(256)) }
        val bitmap = Bitmap.createBitmap(pixels, width, height, Bitmap.Config.ARGB_8888)
        return ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.JPEG, 90, it) }.toByteArray()
    }

    private fun body(camera: String, session: String, event: String, kind: String = "person", picture: ByteArray = jpeg()) = JSONObject()
        .put("camera", camera).put("name", "Backyard").put("kind", kind).put("event", event).put("session", session)
        .put("at", at).put("cropped", true).put("picture", Base64.encodeToString(picture, Base64.NO_WRAP))

    private fun post(body: JSONObject?, raw: ByteArray? = null) =
        routes.answerFor(phoneRequest("/api/camera-picture", NanoHTTPD.Method.POST, body = body, raw = raw))

    /** Waits for [get] (decoding is in the background), at most 10 s. */
    private fun <T> waitFor(what: String, get: () -> T?): T {
        val until = System.currentTimeMillis() + 10_000
        while (true) {
            shadowOf(Looper.getMainLooper()).idle()
            get()?.let { return it }
            check(System.currentTimeMillis() < until) { "never: $what" }
            Thread.sleep(20)
        }
    }

    @Test fun aPictureIsTakenAtOnceAndDrawnAtItsCardsSizeWithRoundedCorners() {
        val cam = camera()
        val b = body(cam, "visit-a", "e-a")
        assertTrue("well over the 64 KB other requests are held to", b.toString().length > 64 * 1024)
        val r = post(b)
        assertEquals(NanoHTTPD.Response.Status.OK, r.status)
        assertTrue(JSONObject(r.bodyText()).getBoolean("ok"))
        val picture = waitFor("the picture") { AlertPictures.forAlert(CameraAlert(cam, "person", "visit-a", "e-a", at)) }
        // As high as a card's picture is (NoticeLook.PICTURE_HEIGHT_DP, at this screen's two pixels a dp), 16:9 as
        // the camera's picture is.
        assertEquals(NoticeLook.PICTURE_HEIGHT_DP * 2, picture.height)
        assertEquals(240, picture.height)
        assertEquals(427, picture.width)
        // Its corners rounded: see-through at the very corner, the picture itself in the middle.
        assertEquals(0, Color.alpha(picture.getPixel(0, 0)))
        assertEquals(255, Color.alpha(picture.getPixel(picture.width / 2, picture.height / 2)))
    }

    /**
     * The family's Mac's message as it posts it (TVCameraPicture.send in blakew316/woodrufffamily), from the one
     * fixture the TVs and the Mac read: this file is the master, the LG's webos/tools/tests/fixtures holds a copy
     * (nest-rules.js), and so does the Mac's Packages/AlertRules/Tests/AlertRulesTests/Fixtures/ in
     * blakew316/woodrufffamily (TVPictureMessageTests). Both shapes: an alert's, and a vehicle's, whose event and
     * visit are sent as empty text.
     */
    @Test fun theMacsMessageIsReadAsTheLgReadsIt() {
        val sent = JSONObject(javaClass.getResourceAsStream("/mac-camera-picture.json")!!.bufferedReader().readText())
        val a = AlertPictures.request(sent.getJSONObject("alert"), now = 5)
        assertEquals(CameraAlert("enterprises/p/devices/front-door", "person", "CjY5Y3VKaTZ-visit", "CiQA2vuxr-event", 1796800000123), a.alert)
        assertEquals(listOf(true, 17, 1796799998000L), listOf(a.cropped, a.rank, a.taken))
        assertEquals(listOf(644, 0xFF, 0xD8, 0xFF), listOf(a.jpeg.size) + a.jpeg.take(3).map { it.toInt() and 0xFF })
        val v = AlertPictures.request(sent.getJSONObject("vehicle"), now = 5)
        assertEquals(CameraAlert("enterprises/p/devices/driveway", "vehicle", null, null, 1796800060000), v.alert)
        assertEquals(listOf(false, 4, 0L, 644), listOf(v.cropped, v.rank, v.taken, v.jpeg.size))
        // The camera's name as the Mac knows it: a vehicle's card has no other (a TV without that camera in its list).
        assertEquals(listOf("Front Door", "Driveway"), listOf(a.name, v.name))
        // One that doesn't say when it happened is taken to have now; a Mac too old to rank its picture ranks it 0.
        val bare = JSONObject().put("camera", "enterprises/p/devices/front-door").put("kind", "person")
            .put("picture", sent.getJSONObject("alert").getString("picture"))
        val old = AlertPictures.request(bare, now = 77)
        assertEquals(listOf(77L, 0, false), listOf(old.alert.at, old.rank, old.cropped))
    }

    @Test fun aVehicleTheMacSawGetsItsCardFromItsPicture() {
        Notices.load(app)
        Notices.dismissLatest()
        val ok = NanoHTTPD.Response.Status.OK
        val now = System.currentTimeMillis()
        fun vehicle(camera: String, at: Long) = body(camera, "", "", kind = "vehicle").put("at", at)
        fun vehicles() = Notices.items.value.filter { it.title == "Vehicle seen" }
        // This TV shows camera alerts: another TV passes them on to it.
        assertEquals(ok, routes.answerFor(phoneRequest("/api/doorbell", NanoHTTPD.Method.POST, body = JSONObject()
            .put("camera", camera()).put("label", "Side Gate").put("kind", "motion").put("from", "Living Room"))).status)
        Notices.dismissLatest()
        // Google sends no event for a vehicle: the Mac's picture of it is all a TV hears, and its card goes up from that.
        val cam = camera()
        assertEquals(ok, post(vehicle(cam, now)).status)
        val card = waitFor("the vehicle's card") { Notices.latest.value?.takeIf { it.title == "Vehicle seen" } }
        assertEquals("Backyard", card.body)
        assertEquals(CameraAlert(cam, "vehicle", null, null, now), card.alert)
        assertEquals(NoticeLook.PICTURE_HEIGHT_DP * 2, card.picture?.height)
        // The same picture passed on by a linked TV, and a better one of the same vehicle: still one card.
        assertEquals(ok, post(vehicle(cam, now)).status)
        assertEquals(ok, post(vehicle(cam, now).put("rank", 9)).status)
        waitFor("the better picture") { AlertPictures.shelved(CameraAlert(cam, "vehicle", null, null, now))?.takeIf { it.rank == 9 } }
        Thread.sleep(150); shadowOf(Looper.getMainLooper()).idle()
        assertEquals(1, vehicles().size)
        Notices.dismissLatest()
        // One that comes long after (the Mac catching up) is only kept, with when it happened: no card.
        val late = camera()
        assertEquals(ok, post(vehicle(late, now - 10 * 60_000L)).status)
        val kept = waitFor("the late vehicle, kept") { vehicles().takeIf { it.size == 2 }?.first { it.id != card.id } }
        assertEquals(now - 10 * 60_000L, kept.at)
        // With its camera, for OK on its row in Notifications.
        assertEquals(late, kept.camera)
        assertNull(Notices.latest.value)
    }

    @Test fun aBodyThatIsntAPictureIsTurnedDown() {
        val cam = camera()
        fun status(body: JSONObject?, raw: ByteArray? = null) = post(body, raw).status
        val bad = NanoHTTPD.Response.Status.BAD_REQUEST
        assertEquals(bad, status(body(cam, "s", "e").apply { remove("camera") }))
        assertEquals(bad, status(body(cam, "s", "e").put("picture", Base64.encodeToString("hello".toByteArray(), Base64.NO_WRAP))))
        assertEquals(bad, status(body(cam, "s", "e").put("picture", "")))
        assertEquals(bad, status(null, raw = "not a picture".toByteArray()))
        assertEquals(bad, status(null, raw = ByteArray(0)))
    }

    @Test fun aCardUpTakesItsPictureInPlace() {
        Notices.load(app)
        Notices.dismissLatest()
        val cam = camera()
        val n = Notices.post(app, NoticeSource.SYSTEM, "Person seen", "Backyard", alert = CameraAlert(cam, "person", "visit-b", "e-b", at))
        assertNull(Notices.latest.value?.picture)
        assertEquals(NanoHTTPD.Response.Status.OK, post(body(cam, "visit-b", "e-b")).status)
        val shown = waitFor("the picture on the card") { Notices.latest.value?.takeIf { it.picture != null } }
        // The same card, with the same words.
        assertEquals(n.id, shown.id)
        assertEquals("Person seen", shown.title)
        // The Notifications list never holds a picture.
        assertNull(Notices.items.value.first { it.id == n.id }.picture)
        Notices.dismissLatest()
    }

    @Test fun aPictureThatComesFirstWaitsForItsCard() {
        Notices.load(app)
        Notices.dismissLatest()
        val cam = camera()
        // The Mac's close-up of the person seen, then the doorbell rings in the same visit (passed on by another TV).
        assertEquals(NanoHTTPD.Response.Status.OK, post(body(cam, "visit-c", "e-person")).status)
        waitFor("the picture") { AlertPictures.forAlert(CameraAlert(cam, "doorbell", "visit-c", null, at)) }
        val r = routes.answerFor(phoneRequest("/api/doorbell", NanoHTTPD.Method.POST, body = JSONObject()
            .put("camera", cam).put("label", "Front Door").put("session", "visit-c").put("event", "e-press").put("at", at)))
        assertEquals(NanoHTTPD.Response.Status.OK, r.status)
        assertEquals(CameraAlert(cam, "doorbell", "visit-c", "e-press", at), Notices.items.value.first().alert)
        val card = Notices.latest.value
        assertEquals("Someone’s at the door", card?.title)
        assertEquals(NoticeLook.PICTURE_HEIGHT_DP * 2, card?.picture?.height)
        Notices.dismissLatest()
    }

    @Test fun anotherVisitsPictureIsntTaken() {
        Notices.load(app)
        Notices.dismissLatest()
        val cam = camera()
        Notices.post(app, NoticeSource.SYSTEM, "Person seen", "Backyard", alert = CameraAlert(cam, "person", "visit-d", "e-d", at))
        assertEquals(NanoHTTPD.Response.Status.OK, post(body(cam, "visit-e", "e-e")).status)
        waitFor("the other picture") { AlertPictures.forAlert(CameraAlert(cam, "person", "visit-e", "e-e", at)) }
        Thread.sleep(200)
        assertEquals("Person seen", Notices.latest.value?.title)
        assertNull(Notices.latest.value?.picture)
        Notices.dismissLatest()
    }
}
