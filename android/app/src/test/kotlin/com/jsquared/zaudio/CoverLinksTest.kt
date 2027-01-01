package com.jsquared.zaudio

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class CoverLinksTest {
    @get:Rule
    val folder = TemporaryFolder()

    // The same values are in test/features/android_auto/cover_links_test.dart.
    private val key = "MDEyMzQ1Njc4OWFiY2RlZjAxMjM0NTY3ODlhYmNkZWY="
    private val source = "ZmlsZTovLy9jb3Zlci5qcGc"
    private val signature = "b5cfe492e6b4eaede6fa3fcc9d9aba8b0a308f7a55a07843a493789839476ec1"

    private fun links(withKey: String? = key): CoverLinks {
        if (withKey != null) File(folder.root, CoverLinks.KEY_NAME).writeText(withKey)
        return CoverLinks(folder.root)
    }

    @Test
    fun `a link signed by the app opens`() = assertTrue(links().isOurs(source, signature))

    @Test
    fun `another source or signature does not`() {
        assertFalse(links().isOurs(source + "A", signature))
        assertFalse(links().isOurs(source, signature.reversed()))
        assertFalse(links().isOurs(source, ""))
    }

    @Test
    fun `nothing opens without a key`() {
        assertFalse(links(withKey = null).isOurs(source, signature))
        assertFalse(links(withKey = "").isOurs(source, signature))
    }
}
