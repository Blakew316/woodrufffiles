package com.woodruff.tvexplorer.ui.components

import android.view.InputDevice
import android.view.KeyCharacterMap
import android.view.KeyEvent
import androidx.compose.ui.focus.FocusDirection
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.woodruff.tvexplorer.remote.TvScreen
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * An arrow pressed on the phone's remote moves the focus off a text box, as the TV's remote's does. Compose does
 * that only for a real remote: the phone's arrows moved the cursor instead, and from the phone the buttons under a
 * box (Cancel, Create, a note's Save) couldn't be reached. Only the phone's arrows, as they go down: the TV's
 * remote and a keyboard's own arrows stay Compose's.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class PhoneArrowTest {
    /** The press and release the phone's remote makes for [code], as [TvScreen] hands them to the window. */
    private fun phone(code: Int, repeat: Int = 0) = TvScreen.events(code, repeat, 10_000L + repeat * 140L)

    @Test fun eachOfThePhonesArrowsMovesTheFocusItsWay() {
        assertEquals(FocusDirection.Up, phoneArrow(phone(KeyEvent.KEYCODE_DPAD_UP).first))
        assertEquals(FocusDirection.Down, phoneArrow(phone(KeyEvent.KEYCODE_DPAD_DOWN).first))
        assertEquals(FocusDirection.Left, phoneArrow(phone(KeyEvent.KEYCODE_DPAD_LEFT).first))
        assertEquals(FocusDirection.Right, phoneArrow(phone(KeyEvent.KEYCODE_DPAD_RIGHT).first))
        // A held arrow's repeats too.
        assertEquals(FocusDirection.Down, phoneArrow(phone(KeyEvent.KEYCODE_DPAD_DOWN, repeat = 1).first))
    }

    @Test fun onlyAsAnArrowGoesDownAndOnlyAnArrow() {
        // Its release moves nothing a second time.
        assertNull(phoneArrow(phone(KeyEvent.KEYCODE_DPAD_DOWN).second))
        // OK, Back and Menu are left as they were.
        assertNull(phoneArrow(phone(KeyEvent.KEYCODE_DPAD_CENTER).first))
        assertNull(phoneArrow(phone(KeyEvent.KEYCODE_BACK).first))
        assertNull(phoneArrow(phone(KeyEvent.KEYCODE_MENU).first))
    }

    @Test fun theTvsRemoteAndAKeyboardsArrowsAreLeftToCompose() {
        // The TV's remote has a device of its own: Compose moves the focus for it already.
        assertNull(phoneArrow(KeyEvent(0L, 0L, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_DOWN, 0, 0, 3, 0, 0, InputDevice.SOURCE_DPAD)))
        // The on-screen keyboard's arrow keys, and a keyboard's: they move the cursor.
        val soft = KeyEvent.FLAG_SOFT_KEYBOARD or KeyEvent.FLAG_KEEP_TOUCH_MODE
        assertNull(phoneArrow(KeyEvent(0L, 0L, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_LEFT, 0, 0, KeyCharacterMap.VIRTUAL_KEYBOARD, 0, soft)))
        assertNull(phoneArrow(KeyEvent(0L, 0L, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_LEFT, 0, 0, KeyCharacterMap.VIRTUAL_KEYBOARD, 0, 0, InputDevice.SOURCE_KEYBOARD)))
    }
}
