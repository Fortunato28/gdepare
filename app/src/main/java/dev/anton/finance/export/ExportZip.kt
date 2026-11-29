package dev.anton.finance.export

import java.io.File
import java.io.OutputStream
import java.util.zip.CRC32
import java.util.zip.Deflater
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Writes the export archive. Pure JVM (no Android), so it is unit-tested.
 * JPEG photos are already compressed: they are STORED (no second compression, much faster);
 * the database and text files are deflated.
 */
object ExportZip {
    /** [files]: path inside the zip -> file on disk. [texts]: path inside the zip -> content. */
    fun write(
        out: OutputStream,
        files: List<Pair<String, File>>,
        texts: List<Pair<String, String>>,
        onProgress: (done: Int, total: Int) -> Unit = { _, _ -> },
    ) {
        ZipOutputStream(out.buffered(1 shl 16)).use { zip ->
            zip.setLevel(Deflater.DEFAULT_COMPRESSION)
            texts.forEach { (name, text) ->
                zip.putNextEntry(ZipEntry(name))
                zip.write(text.toByteArray())
                zip.closeEntry()
            }
            files.forEachIndexed { i, (name, file) ->
                val entry = ZipEntry(name).apply { time = file.lastModified() }
                if (isCompressed(name)) {
                    val crc = CRC32()
                    file.inputStream().buffered(1 shl 16).use { input ->
                        val buf = ByteArray(1 shl 16)
                        while (true) { val n = input.read(buf); if (n < 0) break; crc.update(buf, 0, n) }
                    }
                    entry.method = ZipEntry.STORED
                    entry.size = file.length()
                    entry.compressedSize = file.length()
                    entry.crc = crc.value
                }
                zip.putNextEntry(entry)
                file.inputStream().use { it.copyTo(zip, 1 shl 16) }
                zip.closeEntry()
                onProgress(i + 1, files.size)
            }
        }
    }

    private fun isCompressed(name: String) =
        name.endsWith(".jpg", ignoreCase = true) || name.endsWith(".jpeg", ignoreCase = true) ||
            name.endsWith(".png", ignoreCase = true) || name.endsWith(".webp", ignoreCase = true)
}
