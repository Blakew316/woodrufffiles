package com.woodruff.tvexplorer.notify

import android.app.Application
import android.graphics.Bitmap
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.woodruff.tvexplorer.nest.CameraAlert
import com.woodruff.tvexplorer.nest.Shelved
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * A camera notice keeps which camera it was about and, for the newest ten, the family's Mac's picture as it came, so
 * OK on it in Notifications shows the picture again and opens that camera. Clear takes the pictures with the list.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class NoticePicturesTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val own = Notices.ownScreenUp

    private fun alert(camera: String = "enterprises/p/devices/driveway") =
        CameraAlert(camera, "person", "visit-${System.nanoTime()}", null, System.currentTimeMillis())
    private fun picture(alert: CameraAlert, rank: Int, bytes: ByteArray) =
        Shelved(alert, false, 0L, Bitmap.createBitmap(2, 2, Bitmap.Config.ARGB_8888), rank, bytes, alert.at)
    private fun kept(n: Notice): ByteArray? { NoticePictures.settle(); return NoticePictures.file(app, n.id)?.readBytes() }

    @Before fun freshStart() {
        Notices.load(app)
        Notices.clear(app)
        NoticePictures.settle()
        AppVisibility.foreground = true
    }

    @After fun asItWas() {
        Notices.ownScreenUp = own
        AppVisibility.foreground = false
        Notices.dismissLatest()
        Notices.clear(app)
        NoticePictures.settle()
    }

    @Test fun aCameraNoticeKeepsItsCameraAndOthersHaveNone() {
        val a = alert()
        val seen = Notices.post(app, NoticeSource.SYSTEM, "Person seen", "Driveway", alert = a)
        assertEquals(a.camera, seen.camera)
        assertEquals(a.camera, Notices.items.value.first().camera)
        assertNull(Notices.post(app, NoticeSource.PHONE, "Dinner", "In ten minutes").camera)
    }

    @Test fun thePictureIsKeptForItsNoticeAndABetterOneTakesItsPlace() {
        val a = alert()
        val seen = Notices.post(app, NoticeSource.SYSTEM, "Person seen", "Driveway", alert = a)
        assertNull(kept(seen))
        Notices.pictureCame(app, picture(a, 1, byteArrayOf(1, 2, 3)))
        assertArrayEquals(byteArrayOf(1, 2, 3), kept(seen))
        // The Mac's later, sharper one.
        Notices.pictureCame(app, picture(a, 2, byteArrayOf(4, 5)))
        assertArrayEquals(byteArrayOf(4, 5), kept(seen))
        // A worse one after it changes nothing.
        Notices.pictureCame(app, picture(a, 1, byteArrayOf(9)))
        assertArrayEquals(byteArrayOf(4, 5), kept(seen))
        // Another camera's alert takes none of it.
        val other = Notices.post(app, NoticeSource.SYSTEM, "Person seen", "Backyard", alert = alert("enterprises/p/devices/backyard"))
        assertNull(kept(other))
    }

    @Test fun onlyTheNewestTenCameraNoticesKeepTheirPictureAndClearTakesThemAll() {
        val first = alert()
        val oldest = Notices.post(app, NoticeSource.SYSTEM, "Person seen", "Driveway", alert = first)
        Notices.pictureCame(app, picture(first, 1, byteArrayOf(7)))
        assertNotNull(kept(oldest))
        // Mail in between doesn't count against the ten.
        Notices.post(app, NoticeSource.MAIL, "Your order has shipped", "Arriving Thursday")
        var last = oldest
        repeat(NoticePictures.MAX) { i ->
            val a = alert()
            last = Notices.post(app, NoticeSource.SYSTEM, "Motion seen", "Driveway", alert = a)
            Notices.pictureCame(app, picture(a, 1, byteArrayOf(i.toByte())))
        }
        assertNull(kept(oldest))
        assertNotNull(kept(last))
        assertEquals(NoticePictures.MAX, pictureKeepers(Notices.items.value).size)
        Notices.clear(app)
        assertNull(kept(last))
    }
}
