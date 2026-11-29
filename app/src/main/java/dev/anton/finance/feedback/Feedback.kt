package dev.anton.finance.feedback

import android.content.Intent
import android.net.Uri
import android.os.Build
import dev.anton.finance.BuildConfig
import java.time.LocalDate
import java.time.ZoneId

/** Feedback goes out through the user's own email app; GdePare never sees an email account or password. */
object Feedback {
    const val ADDRESS = "gdepare.feedback@gmail.com"
    const val MONTHLY_LIMIT = 50

    /** Month key like "2026-11" (Belgrade time). */
    fun monthKey(today: LocalDate = LocalDate.now(ZoneId.of("Europe/Belgrade"))): String =
        "%04d-%02d".format(today.year, today.monthValue)

    /** How many are left this month, given the stored month and count. */
    fun left(storedMonth: String?, storedCount: Int, month: String = monthKey()): Int =
        (MONTHLY_LIMIT - if (storedMonth == month) storedCount else 0).coerceAtLeast(0)

    /** The text plus what helps to reproduce a problem: app version, phone, Android, language. No personal data. */
    fun body(text: String, language: String): String = buildString {
        append(text.trim())
        append("\n\n---\n")
        append("GdePare ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})\n")
        append("${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT})\n")
        append("Language: ${language.ifEmpty { java.util.Locale.getDefault().toLanguageTag() }}")
    }

    const val MAX_PICTURES = 5

    /**
     * With pictures. ACTION_SENDTO can't carry attachments, and a mailto: selector on SEND_MULTIPLE
     * fails on many phones ("no email app"). So: find the email apps (those that handle mailto:)
     * and send SEND_MULTIPLE to them directly; if none is found, the normal share sheet.
     */
    fun intentWithPictures(context: android.content.Context, subject: String, body: String, pictures: List<Uri>): Intent {
        val base = Intent(Intent.ACTION_SEND_MULTIPLE)
            .setType("image/jpeg")
            .putExtra(Intent.EXTRA_EMAIL, arrayOf(ADDRESS))
            .putExtra(Intent.EXTRA_SUBJECT, subject)
            .putExtra(Intent.EXTRA_TEXT, body)
            .putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(pictures))
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            .apply {
                clipData = android.content.ClipData.newRawUri(null, pictures.first()).also { c ->
                    pictures.drop(1).forEach { c.addItem(android.content.ClipData.Item(it)) }
                }
            }
        val pm = context.packageManager
        val emailApps = pm.queryIntentActivities(Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:")), 0)
            .map { it.activityInfo.packageName }.distinct()
        val targets = emailApps.map { Intent(base).setPackage(it) }.filter { it.resolveActivity(pm) != null }
        return when (targets.size) {
            0 -> Intent.createChooser(base, null)
            1 -> targets[0]
            else -> Intent.createChooser(targets[0], null).putExtra(Intent.EXTRA_INITIAL_INTENTS, targets.drop(1).toTypedArray())
        }
    }

    /**
     * Copies the picked pictures into cacheDir/feedback as JPEGs of at most 1600 px (smaller email,
     * no originals' metadata such as location) and returns FileProvider links to them.
     */
    suspend fun preparePictures(context: android.content.Context, picked: List<Uri>): List<Uri> =
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            val dir = java.io.File(context.cacheDir, "feedback").apply { deleteRecursively(); mkdirs() }
            picked.mapIndexedNotNull { i, uri ->
                runCatching {
                    val src = android.graphics.ImageDecoder.createSource(context.contentResolver, uri)
                    val bitmap = android.graphics.ImageDecoder.decodeBitmap(src) { decoder, info, _ ->
                        val longest = maxOf(info.size.width, info.size.height)
                        if (longest > 1600) {
                            val k = 1600f / longest
                            decoder.setTargetSize((info.size.width * k).toInt(), (info.size.height * k).toInt())
                        }
                        decoder.allocator = android.graphics.ImageDecoder.ALLOCATOR_SOFTWARE
                    }
                    val file = java.io.File(dir, "picture-${i + 1}.jpg")
                    file.outputStream().use { bitmap.compress(android.graphics.Bitmap.CompressFormat.JPEG, 85, it) }
                    bitmap.recycle()
                    androidx.core.content.FileProvider.getUriForFile(context, "${context.packageName}.files", file)
                }.getOrNull()
            }
        }

    /** mailto: with address, subject and body both in the URI and in extras (email apps read one or the other). */
    fun intent(subject: String, body: String): Intent {
        val uri = Uri.parse("mailto:$ADDRESS?subject=${Uri.encode(subject)}&body=${Uri.encode(body)}")
        return Intent(Intent.ACTION_SENDTO, uri)
            .putExtra(Intent.EXTRA_EMAIL, arrayOf(ADDRESS))
            .putExtra(Intent.EXTRA_SUBJECT, subject)
            .putExtra(Intent.EXTRA_TEXT, body)
    }
}
