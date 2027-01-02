package com.jsquared.zaudio.widget

import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class WidgetCoverTest {
    @Test
    fun aSavedCoverComesBackAsAPictureAndClearingRemovesIt() {
        val dir = java.nio.file.Files.createTempDirectory("widget-cover").toFile()
        val cover = WidgetCover(dir)
        val source = android.graphics.Bitmap.createBitmap(600, 600, android.graphics.Bitmap.Config.ARGB_8888)
        val bytes = java.io.ByteArrayOutputStream().also {
            source.compress(android.graphics.Bitmap.CompressFormat.JPEG, 90, it)
        }.toByteArray()

        cover.save(bytes)
        val picture = cover.bitmap(maxSidePx = 256)

        assertTrue(picture != null)
        assertTrue(picture!!.width <= 512)

        cover.clear()
        assertNull(cover.bitmap())
    }
}
