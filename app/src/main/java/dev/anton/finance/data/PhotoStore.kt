package dev.anton.finance.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import java.io.File
import java.util.UUID

/**
 * Receipt photos live only in filesDir/receipts/ (never MediaStore or the gallery).
 * Photos are never deleted by the app.
 */
class PhotoStore(private val context: Context) {
    private val dir: File get() = File(context.filesDir, DIR).apply { mkdirs() }

    /** Writes [bitmap] as JPEG and returns the path relative to filesDir. Atomic: tmp file + rename. */
    fun saveJpeg(bitmap: Bitmap): String {
        val name = "${System.currentTimeMillis()}_${UUID.randomUUID().toString().take(8)}.jpg"
        val tmp = File(dir, "$name.tmp")
        tmp.outputStream().use { out ->
            check(bitmap.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, out)) { "JPEG compression failed" }
            out.fd.sync()
        }
        val target = File(dir, name)
        check(tmp.renameTo(target)) { "Could not save photo $name" }
        return "$DIR/$name"
    }

    /**
     * Decodes an image picked from the gallery, upright (EXIF applied by ImageDecoder) and
     * scaled down to [MAX_SIDE]. The original in the gallery is not touched.
     */
    fun decodeForImport(uri: Uri): Bitmap {
        val source = ImageDecoder.createSource(context.contentResolver, uri)
        return ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            val longest = maxOf(info.size.width, info.size.height)
            if (longest > MAX_SIDE) {
                val scale = MAX_SIDE.toFloat() / longest
                decoder.setTargetSize((info.size.width * scale).toInt(), (info.size.height * scale).toInt())
            }
        }
    }

    fun file(relativePath: String): File = File(context.filesDir, relativePath)

    /** Decodes a photo scaled down so its width is at least [targetWidth] (never upscaled). */
    fun loadScaled(relativePath: String, targetWidth: Int): Bitmap? {
        val f = file(relativePath)
        if (!f.exists()) return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(f.path, bounds)
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= targetWidth) sample *= 2
        return BitmapFactory.decodeFile(f.path, BitmapFactory.Options().apply { inSampleSize = sample })
    }

    companion object {
        const val DIR = "receipts"

        /** High enough that small receipt text stays readable. */
        const val JPEG_QUALITY = 88

        /** Longest side of the saved photo. 12 MP sensor output fits as is. */
        const val MAX_SIDE = 4096
    }
}
