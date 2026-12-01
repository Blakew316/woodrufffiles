package com.woodruff.tvexplorer.server

import android.app.Application
import android.app.NotificationManager
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.woodruff.tvexplorer.notify.Notices
import com.woodruff.tvexplorer.player.PlayerActivity
import com.woodruff.tvexplorer.settings.StandInKeystore
import com.woodruff.tvexplorer.tvs.TvLinks
import fi.iki.elonen.NanoHTTPD
import fi.iki.elonen.NanoHTTPD.Method
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowSettings

/**
 * Which starts of a Drive film (POST /api/watch) have this TV's player follow a Watch together's leader: one
 * started for a Watch together does, one the phone starts here never does. The phone page's and the family's
 * app's Play on this TV say nothing of it, and were taken as a Watch together: a TV that had left one was pulled
 * to the leader's episode and spot every 10 s under the film the phone had just started. Another TV that doesn't
 * say (a TV on an older Woodruff, the LG TV) is still followed. Through the TV's own server, with the pairing
 * key a phone has and the link key a hub has.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class WatchFollowsTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val routes = CompanionRoutes(app)
    private val token = "abcdefghjkmn"
    private val keys = StandInKeystore(app)
    private val server = TransferServer(0, token, "<html></html>", { emptyList() }, {}, extra = routes::handle, public = { routes.public(it) })
    private lateinit var linkKey: String

    @Before fun aHubLinkedToThisTv() {
        keys.use()
        TvLinks.forgetForTest()
        // Woodruff may come to the front: a start is on screen at once (PendingPlay).
        ShadowSettings.setCanDrawOverlays(true)
        shadowOf(app).clearNextStartedActivities()
        // The hub took this TV's link key with the code shown here.
        val code = TvLinks.newCode()
        linkKey = try { TvLinks.redeem(app, code)!!.getString("key") } finally { TvLinks.cancelCode() }
    }

    @After fun putBack() {
        PendingPlay.clear()
        ShadowSettings.setCanDrawOverlays(false)
        Notices.clear(app)
        Notices.dismissLatest()
        app.getSystemService(NotificationManager::class.java).cancelAll()
        shadowOf(app).clearNextStartedActivities()
        TvLinks.forgetForTest()
        keys.putBack()
    }

    /** Midnight Harbor started here, 45 minutes in, with [key] (a phone's pairing key, or a hub's link key); [extra] adds to what's sent. */
    private fun start(key: String, extra: JSONObject.() -> Unit = {}): Intent {
        val body = JSONObject().put("key", "drive:m1").put("title", "Midnight Harbor (2024).mkv").put("position", 2_710_000).apply(extra)
        val r = server.serve(phoneRequest("/api/watch", Method.POST, params = mapOf("k" to key), body = body))
        assertEquals(r.data.bufferedReader().readText(), NanoHTTPD.Response.Status.OK, r.status)
        val started = shadowOf(app).nextStartedActivity
        assertNotNull("on screen at once", started)
        assertEquals(PlayerActivity::class.java.name, started.component?.className)
        assertEquals(listOf("drive:m1"), started.getStringArrayListExtra("keys"))
        return started
    }

    private val Intent.follows get() = getBooleanExtra("follows", false)

    @Test fun thePhonesPlayOnThisTvNeverFollowsALeader() {
        // As the phone page and the family's app send it: nothing said of a Watch together.
        assertFalse("the phone's Play on this TV", start(token).follows)
        // A resume, and a show's "go on", the same.
        assertFalse(start(token) { put("resume", true) }.follows)
        assertFalse(start(token) { put("latest", true) }.follows)
        // The pairing key as the cookie, as the phone page sends it.
        val body = JSONObject().put("key", "drive:m1").put("title", "Midnight Harbor (2024).mkv").put("position", 0)
        val r = server.serve(phoneRequest("/api/watch", Method.POST, headers = mapOf("cookie" to "tvx=$token"), body = body))
        assertEquals(NanoHTTPD.Response.Status.OK, r.status)
        assertFalse(shadowOf(app).nextStartedActivity.follows)
    }

    @Test fun aWatchTogetherFromAnotherTvFollowsItsLeader() {
        // A TV on this Woodruff says which it is.
        assertTrue("a Watch together", start(linkKey) { put("together", true) }.follows)
        assertFalse("a phone's start passed on by the hub", start(linkKey) { put("together", false) }.follows)
        // A TV that doesn't say (an older Woodruff, the LG TV) starts only Watch together here.
        assertTrue("the LG TV's Watch together", start(linkKey).follows)
    }

    @Test fun whatAStartSaysWins() {
        assertTrue(WatchStart.follows(JSONObject().put("together", true), fromTv = false))
        assertFalse(WatchStart.follows(JSONObject().put("together", false), fromTv = true))
        assertTrue(WatchStart.follows(JSONObject(), fromTv = true))
        assertFalse(WatchStart.follows(JSONObject(), fromTv = false))
        // As a query string would give it.
        assertFalse(WatchStart.follows(JSONObject().put("together", "false"), fromTv = true))
    }
}
