package com.woodruff.tvexplorer.mail

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The inbox listed again as Mail comes back on show, to go in place of the list from the first time: what came
 * since is in it, and what was opened on the TV stays read.
 */
class MailRelistTest {
    private fun mail(uid: Long, seen: Boolean = false) = MailSummary("1", uid, "Bookshop", "Your order $uid", 1_800_000_000_000L + uid, seen)

    @Test fun mailThatCameSinceIsInItNewestFirst() {
        val shown = listOf(mail(7), mail(6, seen = true))
        val fresh = listOf(mail(9), mail(8), mail(7), mail(6, seen = true))
        assertEquals(fresh, relisted(shown, fresh))
    }

    @Test fun aMessageOpenedHereStaysRead() {
        // The TV only reads the inbox: the server still has the message opened here as unread.
        val shown = listOf(mail(7, seen = true), mail(6))
        val fresh = listOf(mail(8), mail(7), mail(6))
        assertEquals(listOf(mail(8), mail(7, seen = true), mail(6)), relisted(shown, fresh))
    }

    @Test fun oneReadElsewhereSinceIsRead() {
        val shown = listOf(mail(7), mail(6))
        val fresh = listOf(mail(7, seen = true), mail(6))
        assertEquals(fresh, relisted(shown, fresh))
    }

    @Test fun oneDeletedElsewhereSinceIsGone() {
        val shown = listOf(mail(7, seen = true), mail(6))
        assertEquals(listOf(mail(6)), relisted(shown, listOf(mail(6))))
    }
}
