package dev.anton.finance.ocr

import android.graphics.Bitmap
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlin.coroutines.resume
import kotlinx.coroutines.suspendCancellableCoroutine

/**
 * ML Kit Latin text recognition (bundled, offline). Cannot read Cyrillic, but reads Latin product names,
 * shop names and digits far better than Tesseract. Lines are rebuilt from word boxes so that a product
 * name and its price on the same printed row end up on one line, like on the paper.
 */
class LatinTextReader {
    private val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)

    suspend fun read(bitmap: Bitmap): String = suspendCancellableCoroutine { cont ->
        recognizer.process(InputImage.fromBitmap(bitmap, 0))
            .addOnSuccessListener { text ->
                val elements = text.textBlocks.flatMap { b -> b.lines.flatMap { it.elements } }
                    .mapNotNull { e -> e.boundingBox?.let { it to e.text } }
                    .sortedBy { it.first.centerY() }
                val rows = mutableListOf<MutableList<Pair<android.graphics.Rect, String>>>()
                for (e in elements) {
                    val row = rows.lastOrNull()
                    val h = e.first.height().coerceAtLeast(1)
                    if (row != null && kotlin.math.abs(row.first().first.centerY() - e.first.centerY()) < h * 0.6) {
                        row += e
                    } else {
                        rows += mutableListOf(e)
                    }
                }
                cont.resume(rows.joinToString("\n") { r -> r.sortedBy { it.first.left }.joinToString(" ") { it.second } })
            }
            .addOnFailureListener { cont.resume("") }
    }

    fun close() = recognizer.close()
}
