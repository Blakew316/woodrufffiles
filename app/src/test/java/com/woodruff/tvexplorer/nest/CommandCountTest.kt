package com.woodruff.tvexplorer.nest

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * POST /api/camera-commands as a TV answers it: the message other devices already send and read stays as it was
 * ({"spent": {"<device>": [ages in ms]}}), and the answer leaves out what the asker just said. Robolectric for
 * org.json and the TV's id. What a hub passes on to whom is [GateTimes]' (StreamHealthTest).
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class CommandCountTest {
    private val c: Context get() = ApplicationProvider.getApplicationContext()

    private fun spent(vararg devices: Pair<String, List<Long>>) =
        JSONObject().put("spent", JSONObject().apply { devices.forEach { (who, ages) -> put(who, JSONArray(ages)) } })

    @Test fun theMessageIsSpentByDeviceAsAges() {
        val known = mapOf("den-tv" to listOf(3_000L, 1_000L), "mac-1f2e3d4c" to listOf(500L))
        val json = CommandCount.toJson(known)
        assertEquals("""{"spent":{"den-tv":[3000,1000],"mac-1f2e3d4c":[500]}}""", json.toString())
        assertEquals(known, CommandCount.fromJson(JSONObject(json.toString())))
        // Nothing to tell is still a message, and what isn't one reads as nothing.
        assertEquals("""{"spent":{}}""", CommandCount.toJson(emptyMap()).toString())
        assertEquals(emptyMap<String, List<Long>>(), CommandCount.fromJson(JSONObject()))
        assertEquals(mapOf("den-tv" to listOf(7L)), CommandCount.fromJson(JSONObject("""{"spent":{"den-tv":[7,-1,"x"],"attic":"no"," ":[1]}}""")))
    }

    @Test fun anAnswerLeavesOutWhatTheAskerJustSaid() {
        // A hub tells this TV what the den and the family's Mac sent: none of it comes back in the answer.
        val answer = CommandCount.receive(c, spent("count-test-den" to listOf(1_000L, 3_000L), "count-test-mac" to listOf(500L)))
        assertTrue(answer.has("spent"))
        assertFalse(answer.getJSONObject("spent").has("count-test-den"))
        assertFalse(answer.getJSONObject("spent").has("count-test-mac"))
        // The Mac tells only its own, and ignores the answer: it gets what this TV knows but for the Mac's.
        val toMac = CommandCount.receive(c, spent("count-test-mac" to listOf(600L))).getJSONObject("spent")
        assertEquals(2, toMac.getJSONArray("count-test-den").length())
        assertFalse(toMac.has("count-test-mac"))
        // An asker that says nothing hears both: this TV counted them.
        val all = CommandCount.receive(c, spent()).getJSONObject("spent")
        assertEquals(2, all.getJSONArray("count-test-den").length())
        assertEquals(1, all.getJSONArray("count-test-mac").length())
    }
}
