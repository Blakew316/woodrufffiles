package com.woodruff.tvexplorer.ui.screens

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A list on show when rows come in above its first one (a new notice in Notifications, new mail in Mail): it keeps
 * the row it had at its top there, so it goes up to the new ones itself, but only from its top.
 */
class NewRowsTest {
    @Test fun atItsTopTheListGoesUpToWhatCame() {
        // One came: the row that was first is the second now, and still the first one showing.
        assertTrue(goesUpToNewRows(came = 1, firstVisible = 1))
        // Four at once, as mail's notices can: the same.
        assertTrue(goesUpToNewRows(came = 4, firstVisible = 4))
        // Asked before the list was laid out again (it still says its first row): the same.
        assertTrue(goesUpToNewRows(came = 4, firstVisible = 0))
    }

    @Test fun scrolledFurtherDownItStaysWhereItsBeingRead() {
        assertFalse(goesUpToNewRows(came = 1, firstVisible = 3))
        assertFalse(goesUpToNewRows(came = 4, firstVisible = 5))
    }

    @Test fun nothingNewMovesNothing() {
        assertFalse(goesUpToNewRows(came = 0, firstVisible = 0))
        assertFalse(goesUpToNewRows(came = 0, firstVisible = 6))
        // The row that was first is gone (the list cleared, a message deleted elsewhere): nothing to go by.
        assertFalse(goesUpToNewRows(came = -1, firstVisible = 0))
    }
}
