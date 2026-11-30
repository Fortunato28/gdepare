package dev.anton.finance.autocat

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.io.ByteArrayOutputStream
import java.io.File

/** Receipt photos for the AI: smaller copies (text stays readable), without the photo's metadata. */
object AiImages {
    /** Longest side sent; providers scale bigger images down anyway. */
    const val MAX_SIDE = 2000
    const val MAX_PHOTOS = 4

    fun jpeg(file: File): ByteArray? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, bounds)
        val longest = maxOf(bounds.outWidth, bounds.outHeight)
        if (longest <= 0) return null
        var sample = 1
        while (longest / (sample * 2) >= MAX_SIDE) sample *= 2
        val decoded = BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = sample }) ?: return null
        val side = maxOf(decoded.width, decoded.height)
        val scaled = if (side > MAX_SIDE) {
            val f = MAX_SIDE.toFloat() / side
            Bitmap.createScaledBitmap(decoded, (decoded.width * f).toInt(), (decoded.height * f).toInt(), true).also { decoded.recycle() }
        } else decoded
        return ByteArrayOutputStream().use { out ->
            scaled.compress(Bitmap.CompressFormat.JPEG, 85, out)
            scaled.recycle()
            out.toByteArray()
        }
    }
}
