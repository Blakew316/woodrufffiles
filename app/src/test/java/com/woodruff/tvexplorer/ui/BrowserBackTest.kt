package com.woodruff.tvexplorer.ui

import android.app.Application
import android.os.Looper
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.woodruff.tvexplorer.ui.screens.SettingsAt
import com.woodruff.tvexplorer.ui.screens.SettingsRequests
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File

/**
 * The file browser opened from Settings (a drive or Browse by type, both on its Storage page): Back at its top
 * returns to that page, as the phone screen does, not to Settings at its first page. Opened from anywhere else
 * it asks Settings for nothing. And a search made from a page of search results looks where that search did,
 * not in the first storage of the list.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class BrowserBackTest {
    private val app get() = ApplicationProvider.getApplicationContext<Application>()
    private val usb get() = File(app.filesDir, "browser-back-usb")
    private val store = ViewModelStore()
    private lateinit var vm: MainViewModel

    @Before fun fresh() {
        usb.mkdirs()
        SettingsRequests.take()
        vm = ViewModelProvider(store, ViewModelProvider.AndroidViewModelFactory.getInstance(app))[MainViewModel::class.java]
    }

    @After fun putBack() {
        // The view model's work stops with it, and what it left on the main thread runs now, not in a later test.
        store.clear()
        shadowOf(Looper.getMainLooper()).idle()
        // No page left asked for: Settings in a later test opens at its first.
        SettingsRequests.take()
        usb.deleteRecursively()
    }

    @Test fun backFromADriveOpenedInSettingsReturnsToItsStoragePage() {
        vm.show(Screen.SETTINGS)
        vm.openRoot(usb, from = Screen.SETTINGS)
        vm.back()
        assertEquals(Screen.SETTINGS, vm.screen.value)
        assertEquals(SettingsAt.STORAGE, SettingsRequests.take())
    }

    @Test fun backGoesUpItsFoldersFirstThenToTheStoragePage() {
        val films = File(usb, "Films").apply { mkdirs() }
        vm.show(Screen.SETTINGS)
        // As Browse by type's Downloads opens its folder: from Settings, with no screen named to go back to.
        vm.openFolder(usb)
        vm.openFolder(films)
        vm.back()
        assertEquals(Screen.BROWSER, vm.screen.value)
        assertEquals(Location.Folder(usb), vm.browser.value.location)
        assertNull("nothing asked of Settings while there's a folder to go back to", SettingsRequests.asked.value)
        vm.back()
        assertEquals(Screen.SETTINGS, vm.screen.value)
        assertEquals(SettingsAt.STORAGE, SettingsRequests.take())
    }

    @Test fun backPressedAgainBeforeSettingsIsDrawnLeavesSettingsUp() {
        vm.show(Screen.SETTINGS)
        vm.openRoot(usb, from = Screen.SETTINGS)
        vm.back()
        // The browser is still there for a frame, and a second press reaches its Back: not on to Home, with the
        // Storage page left asked for the next time Settings opens.
        vm.back()
        assertEquals(Screen.SETTINGS, vm.screen.value)
        assertEquals(SettingsAt.STORAGE, SettingsRequests.take())
    }

    @Test fun backFromAFolderOpenedElsewhereAsksSettingsForNothing() {
        vm.openRoot(usb)
        vm.back()
        assertEquals(Screen.HOME, vm.screen.value)
        assertNull(SettingsRequests.take())
    }

    @Test fun aSearchFromSearchResultsLooksWhereThatSearchDid() {
        vm.openRoot(usb)
        vm.search("beach")
        assertEquals(Location.Search(usb, "beach"), vm.browser.value.location)
        // On the results there's no folder to search in: the same drive again, not the TV's first storage.
        vm.search("lake")
        assertEquals(Location.Search(usb, "lake"), vm.browser.value.location)
    }
}
