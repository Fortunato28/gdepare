package dev.anton.finance.util

import android.content.Context
import android.util.Log
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * GdePare's own log: a small text file inside the app (filesDir/logs), kept across restarts, unlike
 * logcat, which Android overwrites within an hour. Answers "why didn't it catch that payment yesterday".
 * Never leaves the phone by itself; also written to logcat.
 */
object AppLog {
    private const val MAX_BYTES = 512 * 1024L
    private var dir: File? = null
    private val time = DateTimeFormatter.ofPattern("MM-dd HH:mm:ss").withZone(ZoneId.of("Europe/Belgrade"))

    fun init(context: Context) {
        dir = File(context.filesDir, "logs").apply { mkdirs() }
    }

    fun i(tag: String, message: String) = write("I", tag, message, null)
    fun w(tag: String, message: String, e: Throwable? = null) = write("W", tag, message, e)
    fun e(tag: String, message: String, e: Throwable? = null) = write("E", tag, message, e)

    /** The log, oldest first (the previous file, then the current one). */
    fun read(): String = dir?.let { d -> listOf("gdepare.log.1", "gdepare.log").map { File(d, it) }.filter { it.exists() }.joinToString("") { it.readText() } }.orEmpty()

    @Synchronized
    private fun write(level: String, tag: String, message: String, e: Throwable?) {
        when (level) {
            "E" -> Log.e(tag, message, e)
            "W" -> Log.w(tag, message, e)
            else -> Log.i(tag, message)
        }
        val d = dir ?: return
        runCatching {
            val file = File(d, "gdepare.log")
            if (file.length() > MAX_BYTES) file.renameTo(File(d, "gdepare.log.1"))
            val cause = e?.let { " | ${it.javaClass.simpleName}: ${it.message}" }.orEmpty()
            file.appendText("${time.format(Instant.now())} $level/$tag: $message$cause\n")
        }
    }
}
