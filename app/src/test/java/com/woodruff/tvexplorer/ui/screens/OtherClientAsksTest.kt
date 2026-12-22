package com.woodruff.tvexplorer.ui.screens

import android.app.Application
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.requestFocus
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.test.core.app.ApplicationProvider
import androidx.test.espresso.Espresso
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.woodruff.tvexplorer.cloud.DriveViewModel
import com.woodruff.tvexplorer.cloud.FamilySync
import com.woodruff.tvexplorer.cloud.GoogleAuth
import com.woodruff.tvexplorer.cloud.GoogleAuth.Grant
import com.woodruff.tvexplorer.settings.SecretStore
import com.woodruff.tvexplorer.settings.StandInKeystore
import com.woodruff.tvexplorer.ui.MainViewModel
import com.woodruff.tvexplorer.ui.theme.Palette
import com.woodruff.tvexplorer.ui.theme.TvExplorerTheme
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * Streaming's sign-in page asks before "Use a different Google Cloud client" removes the keys and every Google
 * sign-in on this TV: it's the page's only button, so the focus comes in on it. The question opens on Cancel; Cancel
 * and Back keep everything, with the focus on the button again; Remove does it, and the focus goes on to the button
 * the page has then.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], qualifiers = "w960dp-h540dp-land-television-xhdpi")
class OtherClientAsksTest {
    @get:Rule val compose = createComposeRule()
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val secrets = StandInKeystore(app)
    private val owner = ViewModelStore()
    private val id = "123-abc.apps.googleusercontent.com"

    /** Google ended this TV's Drive sign-in; its keys and the calendar's sign-in are kept. */
    @Before fun setUp() {
        secrets.use()
        SecretStore.get(app).apply {
            put(GoogleAuth.K_CLIENT_ID, id)
            put(GoogleAuth.K_CLIENT_SECRET, "secret")
            put(Grant.DRIVE.endedKey, "1800000000000")
            put(Grant.CALENDAR.refreshKey, "calendar-refresh")
        }
        FamilySync.setEnabled(app, false)
    }

    @After fun putBack() {
        owner.clear()
        secrets.putBack()
    }

    private fun button(label: String) = compose.onNode(hasText(label) and hasClickAction())

    private fun waitForFocusOn(label: String) = compose.waitUntil(5_000) { runCatching { button(label).assertIsFocused() }.isSuccess }

    /** OK on the page's button: the question, with Cancel focused. */
    private fun ask() {
        button("Use a different Google Cloud client").performSemanticsAction(SemanticsActions.OnClick)
        compose.waitUntil(5_000) { compose.onAllNodes(isDialog()).fetchSemanticsNodes().isNotEmpty() }
        compose.onNode(hasText("Use a different Google Cloud client?")).assertExists()
        compose.onNode(hasText("Signs out and deletes the saved Client ID and secret from this TV.")).assertExists()
        button("Remove").assertExists()
        waitForFocusOn("Cancel")
        everythingKept()
    }

    private fun everythingKept() {
        assertEquals(id, GoogleAuth.clientId(app))
        assertEquals("secret", GoogleAuth.clientSecret(app))
        assertEquals("calendar-refresh", SecretStore.get(app).get(Grant.CALENDAR.refreshKey))
    }

    private fun waitForTheQuestionToGo() = compose.waitUntil(5_000) { compose.onAllNodes(isDialog()).fetchSemanticsNodes().isEmpty() }

    @Test fun nothingIsRemovedBeforeRemoveIsPressed() {
        val vm = MainViewModel(app)
        val drive = ViewModelProvider(owner, ViewModelProvider.AndroidViewModelFactory.getInstance(app))[DriveViewModel::class.java]
        compose.setContent { TvExplorerTheme { Box(Modifier.fillMaxSize().background(Palette.background)) { DriveScreen(vm, drive) } } }
        button("Use a different Google Cloud client").requestFocus()
        waitForFocusOn("Use a different Google Cloud client")

        ask()
        Espresso.pressBack()
        waitForTheQuestionToGo()
        everythingKept()
        waitForFocusOn("Use a different Google Cloud client")

        ask()
        button("Cancel").performSemanticsAction(SemanticsActions.OnClick)
        waitForTheQuestionToGo()
        everythingKept()
        waitForFocusOn("Use a different Google Cloud client")

        ask()
        button("Remove").performSemanticsAction(SemanticsActions.OnClick)
        waitForTheQuestionToGo()
        // Step 1 again, on its own button.
        waitForFocusOn("Open Settings")
        assertNull(GoogleAuth.clientId(app))
        assertNull(GoogleAuth.clientSecret(app))
        assertNull(SecretStore.get(app).get(Grant.CALENDAR.refreshKey))
        compose.onNode(hasText("Set up Google Drive")).assertExists()
    }
}
