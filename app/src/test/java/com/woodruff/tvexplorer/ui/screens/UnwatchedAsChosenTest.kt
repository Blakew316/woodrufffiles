package com.woodruff.tvexplorer.ui.screens

import com.woodruff.tvexplorer.cloud.DriveFile
import com.woodruff.tvexplorer.cloud.Library
import com.woodruff.tvexplorer.cloud.LibraryFilter
import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.concurrent.ConcurrentHashMap

/**
 * Unwatched's list while it stays up: sorted again (new episodes changing, the listing refreshed), it leaves out
 * what it left out when it was chosen and no more, so a title started meanwhile stays where the focus is.
 */
class UnwatchedAsChosenTest {
    private fun show(id: String, name: String) = DriveFile(id, name, DriveFile.FOLDER_MIME, 0, 0, null)

    private val shows = listOf(show("bluey", "Bluey"), show("dark", "Dark (2017)"), show("lost", "Lost"), show("office", "The Office (US)"))
    private val unwatched = LibraryFilter(unwatched = true)
    private fun ids(files: List<DriveFile>) = files.map { it.id }

    @Test fun aShowStartedWhileTheListIsUpStaysInIt() {
        val asked = ConcurrentHashMap<String, Boolean>()
        // As it was chosen: Dark already started.
        val chosen = Library.apply(shows, unwatched, asFirstAsked(asked) { it.id == "dark" })
        assertEquals(listOf("bluey", "lost", "office"), ids(chosen))
        // Lost's new episode started since: sorted again, it's still there.
        val again = Library.apply(shows, unwatched, asFirstAsked(asked) { it.id == "dark" || it.id == "lost" })
        assertEquals(chosen, again)
    }

    @Test fun chosenOrOpenedAgainItsAsWatchedNow() {
        val asked = ConcurrentHashMap<String, Boolean>()
        Library.apply(shows, unwatched, asFirstAsked(asked) { it.id == "dark" })
        // A new list (nothing asked yet): what's been started since is left out.
        val again = Library.apply(shows, unwatched, asFirstAsked(ConcurrentHashMap()) { it.id == "dark" || it.id == "lost" })
        assertEquals(listOf("bluey", "office"), ids(again))
    }

    @Test fun aTitleNewToTheListingIsAskedAsItComes() {
        val asked = ConcurrentHashMap<String, Boolean>()
        Library.apply(shows, unwatched, asFirstAsked(asked) { it.id == "dark" })
        // The listing refreshed with two more shows, one of them started already on another TV.
        val more = shows + show("andor", "Andor") + show("fargo", "Fargo")
        val again = Library.apply(more, unwatched, asFirstAsked(asked) { it.id == "dark" || it.id == "lost" || it.id == "fargo" })
        assertEquals(listOf("andor", "bluey", "lost", "office"), ids(again))
    }
}
