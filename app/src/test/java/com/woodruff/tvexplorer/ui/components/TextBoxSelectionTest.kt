package com.woodruff.tvexplorer.ui.components

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * What a text box opens with selected, which is what the first key typed on the TV replaces. A file's name
 * without its extension, as always. The IMAP server's "imap." with nothing selected and the cursor after it:
 * selected as a name, "imap" was typed over and the dot left behind the server's name ("mail.example.com.").
 * A saved Client ID whole: selected as a name, its ".com" stayed behind the new one.
 */
class TextBoxSelectionTest {
    private fun selected(initial: String, cursorAtEnd: Boolean = false, selectAll: Boolean = false) =
        firstSelection(initial, cursorAtEnd, selectAll).let { it.start to it.end }

    @Test fun aNameIsSelectedWithoutItsExtension() {
        assertEquals(0 to 8, selected("Holidays.mp4"))
        assertEquals(0 to 7, selected("Archive.zip"))
        // No extension: all of it. A name that starts with its dot: all of it too.
        assertEquals(0 to 10, selected("New folder"))
        assertEquals(0 to 7, selected(".hidden"))
        assertEquals(0 to 0, selected(""))
    }

    @Test fun theImapServerIsTypedOnFromItsStart() {
        // Nothing selected, the cursor after the dot: what's typed follows "imap.".
        assertEquals(5 to 5, selected("imap.", cursorAtEnd = true))
        assertEquals(0 to 0, selected("", cursorAtEnd = true))
    }

    @Test fun aSavedKeyIsSelectedWhole() {
        val id = "1234-abcd.apps.googleusercontent.com"
        assertEquals(0 to id.length, selected(id, selectAll = true))
        // As a name it left ".com" out, behind whatever was typed.
        assertEquals(0 to id.length - 4, selected(id))
        assertEquals(0 to 0, selected("", selectAll = true))
    }
}
