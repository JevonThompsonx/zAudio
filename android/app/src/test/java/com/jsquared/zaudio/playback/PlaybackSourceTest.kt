package com.jsquared.zaudio.playback

import android.content.Context
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.PlaybackException
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSpec
import androidx.test.core.app.ApplicationProvider
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(UnstableApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class PlaybackSourceTest {
    @Test
    fun `a downloaded file can be opened`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val file = File(context.cacheDir, "a book.mp3").apply { writeBytes(byteArrayOf(1, 2, 3)) }
        val source = playbackDataSourceFactory(context).createDataSource()

        val length = source.open(DataSpec(Uri.parse(file.toURI().toString())))
        source.close()

        assertEquals(3L, length)
    }

    @Test
    fun `no error text repeats the player's own words`() {
        val codes = listOf(
            PlaybackException.ERROR_CODE_IO_UNSPECIFIED,
            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
            PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS,
            PlaybackException.ERROR_CODE_DECODING_FAILED,
            PlaybackException.ERROR_CODE_UNSPECIFIED,
        )
        codes.forEach { assertFalse(playbackErrorText(it).contains("Source error")) }
    }
}
