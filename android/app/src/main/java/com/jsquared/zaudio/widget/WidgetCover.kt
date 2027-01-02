package com.jsquared.zaudio.widget

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.io.File

/** The cover of the last book, as a small file in the app's own storage. */
class WidgetCover(dir: File) {
    private val file = File(dir, "widget-cover.jpg")
    private val temp = File(dir, "widget-cover.tmp")

    fun save(bytes: ByteArray) {
        temp.writeBytes(bytes)
        if (!temp.renameTo(file)) {
            file.delete()
            temp.renameTo(file)
        }
    }

    fun clear() {
        file.delete()
        temp.delete()
    }

    /** The picture at the size the widget shows it. Null when there is none or it cannot be read. */
    fun bitmap(maxSidePx: Int = 256): Bitmap? {
        if (!file.exists()) return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        val largest = maxOf(bounds.outWidth, bounds.outHeight)
        while (largest / sample > maxSidePx * 2) sample *= 2
        return BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = sample })
    }
}
