package com.jsquared.zaudio

import java.io.File
import java.security.MessageDigest
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * Tells the links that zAudio made from links that another app made up.
 * cover_links.dart writes the key to [folder] and signs the links.
 */
class CoverLinks(private val folder: File) {
    fun isOurs(source: String, signature: String): Boolean {
        val file = File(folder, KEY_NAME)
        val key = if (file.isFile) file.readBytes() else return false
        if (key.size < MIN_KEY) return false
        val mac = Mac.getInstance("HmacSHA256").apply { init(SecretKeySpec(key, "HmacSHA256")) }
        val expected = mac.doFinal(source.toByteArray()).joinToString("") { "%02x".format(it) }
        return MessageDigest.isEqual(expected.toByteArray(), signature.toByteArray())
    }

    companion object {
        const val KEY_NAME = "cover_links.key"
        private const val MIN_KEY = 32
    }
}
