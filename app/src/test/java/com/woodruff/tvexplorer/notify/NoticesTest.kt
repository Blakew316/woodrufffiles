package com.woodruff.tvexplorer.notify

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NoticesTest {
    @Test fun aRelayedMessageShowsOnce() {
        val seen = RecentIds(10)
        assertTrue(seen.add("event-1"))
        assertFalse(seen.add("event-1"))
        assertTrue(seen.add("event-2"))
    }

    @Test fun messagesWithoutAnIdAlwaysShow() {
        val seen = RecentIds(10)
        assertTrue(seen.add(null))
        assertTrue(seen.add(""))
        assertTrue(seen.add(" "))
        assertTrue(seen.add(""))
    }

    @Test fun onlyTheLatestIdsAreRemembered() {
        val seen = RecentIds(2)
        seen.add("a"); seen.add("b"); seen.add("c")
        // "a" was forgotten to make room; "b" and "c" are still known.
        assertTrue(seen.add("a"))
        assertFalse(seen.add("c"))
    }

    @Test fun aCardWhosePictureComesLateStaysLongEnoughToLookAtIt() {
        // Up at 0 for 7 s. No picture, or one it went up with: its usual time.
        assertEquals(7_000L, cardLeftMs(shownAt = 0, showMs = 7_000, pictureAt = null, now = 0))
        assertEquals(4_000L, cardLeftMs(0, 7_000, null, 3_000))
        // The picture comes 5 s in: 6 s from then to look at it, not the 2 s that were left.
        assertEquals(6_000L, cardLeftMs(0, 7_000, 5_000, 5_000))
        // It comes early: the card's usual time is already longer.
        assertEquals(6_500L, cardLeftMs(0, 7_000, 500, 500))
        // Never past 13 s in all, however late the picture or however many follow.
        assertEquals(1_000L, cardLeftMs(0, 7_000, 12_000, 12_000))
        assertEquals(0L, cardLeftMs(0, 7_000, 14_000, 14_000))
        // A doorbell's 25 s is never cut short by its picture.
        assertEquals(20_000L, cardLeftMs(0, 25_000, 5_000, 5_000))
    }

    @Test fun homesRowForACameraAlertSaysWhichCamera() {
        fun notice(source: NoticeSource, title: String, body: String) = Notice(1, source, title, body, 0)
        assertEquals("Backyard · 7:42 PM", glanceSub(notice(NoticeSource.SYSTEM, "Person seen", "Backyard"), "7:42 PM"))
        assertEquals("Front Door · Dec 8, 2026, 7:42 PM", glanceSub(notice(NoticeSource.SYSTEM, "Someone’s at the door", "Front Door"), "Dec 8, 2026, 7:42 PM"))
        assertEquals("A camera · 7:42 PM", glanceSub(notice(NoticeSource.SYSTEM, "Motion seen", "A camera"), "7:42 PM"))
        // Anything else keeps its time alone: its words are its own, and long.
        assertEquals("7:42 PM", glanceSub(notice(NoticeSource.SYSTEM, "TV linked", "Den can now see what’s playing here."), "7:42 PM"))
        assertEquals("7:42 PM", glanceSub(notice(NoticeSource.PHONE, "Person seen", "Backyard"), "7:42 PM"))
        assertEquals("7:42 PM", glanceSub(notice(NoticeSource.MAIL, "Motion seen", "from a shop"), "7:42 PM"))
    }

    @Test fun theDoorbellStaysUpLonger() {
        fun notice(chime: Chime.Sound?) = Notice(1, NoticeSource.SYSTEM, "Someone's at the door", "Front door", 0, chime = chime)
        assertEquals(25_000L, notice(Chime.Sound.DOORBELL).showMs)
        assertEquals(7_000L, notice(Chime.Sound.ANNOUNCE).showMs)
        assertEquals(7_000L, notice(null).showMs)
    }
}
