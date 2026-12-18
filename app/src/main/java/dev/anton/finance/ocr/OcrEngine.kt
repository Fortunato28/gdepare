package dev.anton.finance.ocr

import android.content.Context
import android.graphics.BitmapFactory
import android.util.Log
import com.googlecode.leptonica.android.Binarize
import com.googlecode.leptonica.android.Convert
import com.googlecode.leptonica.android.ReadFile
import com.googlecode.tesseract.android.TessBaseAPI
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * Offline text recognition with Tesseract (stage 12). ML Kit text recognition cannot read Cyrillic,
 * Tesseract can (Serbian Cyrillic + Latin + English). The "best" models are downloaded once
 * (~30 MB) into filesDir/ocr/tessdata instead of making the app bigger.
 */
class OcrEngine(private val context: Context) {
    private val baseDir: File get() = File(context.filesDir, "ocr")
    private val tessdata: File get() = File(baseDir, "tessdata").apply { mkdirs() }

    fun modelsReady(): Boolean = LANGUAGES.all { File(tessdata, "$it.traineddata").length() > MIN_MODEL_SIZE }

    /** Downloads missing language models. Returns false if something could not be downloaded. */
    fun ensureModels(
        client: OkHttpClient = OkHttpClient.Builder().callTimeout(5, TimeUnit.MINUTES).build(),
        languages: List<String> = LANGUAGES,
    ): Boolean {
        for (lang in languages) {
            val target = File(tessdata, "$lang.traineddata")
            if (target.length() > MIN_MODEL_SIZE) continue
            val tmp = File(tessdata, "$lang.traineddata.tmp")
            try {
                client.newCall(Request.Builder().url(MODEL_URL.format(lang)).build()).execute().use { r ->
                    if (!r.isSuccessful) return false
                    tmp.outputStream().use { out -> r.body.byteStream().copyTo(out) }
                }
                if (tmp.length() <= MIN_MODEL_SIZE || !tmp.renameTo(target)) return false
            } catch (e: IOException) {
                Log.w(TAG, "Model $lang download failed", e)
                tmp.delete()
                return false
            }
        }
        return true
    }

    /**
     * Two passes per photo: the page as is (automatic layout), and an adaptively binarised copy read as
     * one block of text. Together they recover amounts that one pass misreads (tested on real receipts).
     */
    suspend fun recognize(photo: File): List<String> = recognizeWith(photo).texts

    /** The texts and the Tesseract languages they were read with. */
    class Recognized(val texts: List<String>, val languages: List<String>)

    /**
     * A Thai receipt (told by what ML Kit reads of it: "VAT Included", a Buddhist-era date, THB...) is
     * read with the Thai model instead of the Serbian ones; it is downloaded the first time (7.6 MB).
     */
    suspend fun recognizeWith(photo: File): Recognized {
        val bitmap = BitmapFactory.decodeFile(photo.path) ?: return Recognized(emptyList(), LANGUAGES)
        // Pass 0: ML Kit (Latin). Its text goes first: it is the most reliable for digits and Latin names.
        val latin = runCatching { LatinTextReader().let { r -> r.read(bitmap).also { r.close() } } }.getOrDefault("")
        val languages = if (ReceiptTextParser.thaiMarkers(latin) >= 2 && ensureModels(languages = THAI)) THAI else LANGUAGES
        val api = TessBaseAPI()
        try {
            if (!api.init(baseDir.path, languages.joinToString("+"), TessBaseAPI.OEM_LSTM_ONLY)) return Recognized(emptyList(), languages)
            api.pageSegMode = TessBaseAPI.PageSegMode.PSM_AUTO
            api.setImage(bitmap)
            val pass1 = api.utF8Text.orEmpty()

            val pix = ReadFile.readBitmap(bitmap)
            val gray = Convert.convertTo8(pix)
            val bin = Binarize.sauvolaBinarizeTiled(gray)
            api.pageSegMode = TessBaseAPI.PageSegMode.PSM_SINGLE_BLOCK
            api.setImage(bin)
            val pass2 = api.utF8Text.orEmpty()
            listOf(pix, gray, bin).forEach { runCatching { it.recycle() } }
            return Recognized(listOf(latin, pass1, pass2).filter { it.isNotBlank() }, languages)
        } finally {
            api.recycle()
            bitmap.recycle()
        }
    }

    companion object {
        private const val TAG = "OcrEngine"
        val LANGUAGES = listOf("srp", "srp_latn", "eng")
        val THAI = listOf("tha", "eng")
        const val ENGINE = "mlkit-latin + tesseract-5 lstm best"
        private const val MIN_MODEL_SIZE = 1_000_000L
        private const val MODEL_URL = "https://github.com/tesseract-ocr/tessdata_best/raw/main/%s.traineddata"
    }
}
