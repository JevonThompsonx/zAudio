package com.jsquared.zaudio.data.download

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class DownloadPathTest {
    @get:Rule
    val tmp = TemporaryFolder()

    @Test
    fun `sanitizeId strips path separators and dots`() {
        assertEquals("item_etc_passwd", DownloadManager.sanitizeId("item/../etc/passwd"))
        assertEquals("ab_c_d", DownloadManager.sanitizeId("ab c/d"))
        assertEquals("item", DownloadManager.sanitizeId("../../../"))
        assertEquals("item", DownloadManager.sanitizeId("   "))
    }

    @Test
    fun `safeFileName keeps basename only`() {
        assertEquals("track.mp3", DownloadManager.safeFileName("../nested/track.mp3"))
        assertEquals("c", DownloadManager.safeFileName("a b/c"))
        assertEquals("file.bin", DownloadManager.safeFileName(""))
    }

    @Test
    fun `safeChild keeps paths inside root`() {
        val root = tmp.newFolder("downloads")
        val child = DownloadManager.safeChild(root, "abc123")

        assertTrue(child.path.startsWith(root.canonicalPath + File.separator))
        assertEquals(File(root, "abc123").canonicalPath, child.canonicalPath)
    }

    @Test(expected = IllegalArgumentException::class)
    fun `safeChild rejects traversal`() {
        val root = tmp.newFolder("downloads2")
        DownloadManager.safeChild(root, "../escape")
    }
}
