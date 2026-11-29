package dev.anton.finance.ui.camera

import android.graphics.Bitmap
import androidx.camera.mlkit.vision.MlKitAnalyzer
import androidx.camera.view.CameraController
import androidx.compose.ui.geometry.Offset
import com.google.mlkit.vision.barcode.BarcodeScanner
import com.google.mlkit.vision.barcode.BarcodeScannerOptions
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.common.InputImage
import java.util.concurrent.Executor
import kotlin.coroutines.resume
import kotlinx.coroutines.suspendCancellableCoroutine

/** A QR code seen in the live preview. [corners] are in PreviewView pixels. */
data class LiveCode(val rawValue: String, val corners: List<Offset>)

/** ML Kit QR scanning (bundled model, works offline). */
class QrScanner : AutoCloseable {
    private val scanner: BarcodeScanner = BarcodeScanning.getClient(
        BarcodeScannerOptions.Builder().setBarcodeFormats(Barcode.FORMAT_QR_CODE).build(),
    )

    /** Raw values of all QR codes in a still image. Empty on failure. */
    suspend fun scan(bitmap: Bitmap): List<String> = suspendCancellableCoroutine { cont ->
        scanner.process(InputImage.fromBitmap(bitmap, 0))
            .addOnSuccessListener { codes -> cont.resume(codes.mapNotNull { it.rawValue }) }
            .addOnFailureListener { cont.resume(emptyList()) }
    }

    /**
     * Thorough scan of a still photo: the whole image first, then overlapping tiles.
     * ML Kit downsizes big images internally, which loses dense receipt QRs; a tile keeps more detail.
     */
    suspend fun scanThorough(bitmap: Bitmap, accept: (String) -> Boolean): String? {
        scan(bitmap).firstOrNull(accept)?.let { return it }
        val w = bitmap.width
        val h = bitmap.height
        val tw = w * 6 / 10
        val th = h * 6 / 10
        for (fy in listOf(0.2f, 0.4f, 0f)) {
            for (fx in listOf(0.2f, 0f, 0.4f)) {
                val x = (w * fx).toInt().coerceAtMost(w - tw)
                val y = (h * fy).toInt().coerceAtMost(h - th)
                val tile = Bitmap.createBitmap(bitmap, x, y, tw, th)
                val hit = scan(tile).firstOrNull(accept)
                tile.recycle()
                if (hit != null) return hit
            }
        }
        return null
    }

    /** Live analyzer; results come with corner points already mapped to the preview view. */
    fun liveAnalyzer(executor: Executor, onResult: (List<LiveCode>) -> Unit) = MlKitAnalyzer(
        listOf(scanner),
        CameraController.COORDINATE_SYSTEM_VIEW_REFERENCED,
        executor,
    ) { result ->
        val codes = result.getValue(scanner).orEmpty().mapNotNull { b ->
            val raw = b.rawValue ?: return@mapNotNull null
            LiveCode(raw, b.cornerPoints.orEmpty().map { Offset(it.x.toFloat(), it.y.toFloat()) })
        }
        onResult(codes)
    }

    override fun close() = scanner.close()
}
