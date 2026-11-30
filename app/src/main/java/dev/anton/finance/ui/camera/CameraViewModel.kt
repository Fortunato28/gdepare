package dev.anton.finance.ui.camera

import android.graphics.Bitmap
import android.graphics.Matrix
import android.net.Uri
import android.util.Log
import androidx.camera.core.ImageProxy
import androidx.compose.ui.geometry.Offset
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.anton.finance.data.CaptureRepository
import dev.anton.finance.data.PhotoStore
import dev.anton.finance.data.db.PhotoOutcome
import dev.anton.finance.data.db.ReceiptSource
import dev.anton.finance.util.FiscalQr
import kotlin.math.max
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class LiveQr { NONE, FISCAL, OTHER }

/** What happened in the camera, shown as a short message on the main screen. */
enum class ScanResult { SAVED, DUPLICATE, NO_QR, IMPORTED, IMPORTED_SEVERAL }

/** The camera closes; [result] is null when nothing was saved or photos were added to an open receipt. */
data class CameraExit(val result: ScanResult?)

data class CameraUiState(
    val liveQr: LiveQr = LiveQr.NONE,
    /** Outline of the detected QR in preview pixels. */
    val qrCorners: List<Offset> = emptyList(),
    val receiptId: Long? = null,
    val photosThisSession: Int = 0,
    val saving: Boolean = false,
    val importing: Boolean = false,
    /** Set when the screen should take a picture by itself (QR held steady). */
    val autoCaptureRequest: Boolean = false,
    val message: CameraMessage? = null,
    val exit: CameraExit? = null,
)

enum class CameraMessage { SAVED_NO_QR, PHOTO_ADDED, QR_ADDED, DUPLICATE, SAVE_FAILED, IMPORT_FAILED }

/**
 * Two modes:
 * - new receipt (opened from the home screen): as soon as a fiscal QR is held steady the photo is
 *   taken automatically and the receipt opens. Without QR the shutter is used and more photos can follow;
 * - add photos to an existing receipt: manual shutter, every photo is attached to it.
 */
class CameraViewModel(
    private val repository: CaptureRepository,
    savedState: SavedStateHandle,
) : ViewModel() {
    private val initialReceiptId: Long? = savedState.get<Long>("receiptId")?.takeIf { it > 0 }
    val addPhotosMode: Boolean = initialReceiptId != null

    /** Opened from "Import from gallery": show the photo picker right away. */
    val galleryOnStart: Boolean = savedState.get<Boolean>("gallery") == true

    private val _state = MutableStateFlow(CameraUiState(receiptId = initialReceiptId))
    val state: StateFlow<CameraUiState> = _state.asStateFlow()

    val qrScanner = QrScanner()

    @Volatile private var lastLiveFiscal: Pair<String, Long>? = null
    private var stableUrl: String? = null
    private var stableFrames = 0
    private var autoFired = false

    /** Live frames (main thread). */
    fun onLiveCodes(codes: List<LiveCode>) {
        val fiscal = codes.firstOrNull { FiscalQr.parse(it.rawValue) != null }
        val shown = fiscal ?: codes.firstOrNull()
        val live = when {
            fiscal != null -> LiveQr.FISCAL
            codes.isNotEmpty() -> LiveQr.OTHER
            else -> LiveQr.NONE
        }
        val url = fiscal?.let { FiscalQr.parse(it.rawValue) }
        if (url != null) lastLiveFiscal = url to System.currentTimeMillis()

        stableFrames = if (url != null && url == stableUrl) stableFrames + 1 else if (url != null) 1 else 0
        stableUrl = url

        val s = _state.value
        val fireAuto = !addPhotosMode && !autoFired && !s.saving && !s.importing && s.exit == null &&
            stableFrames >= STABLE_FRAMES_FOR_AUTO
        if (fireAuto) autoFired = true
        _state.update {
            it.copy(
                liveQr = live,
                qrCorners = shown?.corners.orEmpty(),
                autoCaptureRequest = it.autoCaptureRequest || fireAuto,
            )
        }
    }

    fun onAutoCaptureHandled() = _state.update { it.copy(autoCaptureRequest = false) }

    fun onCaptureStarted() = _state.update { it.copy(saving = true) }

    fun onCaptureFailed() {
        autoFired = false
        _state.update { it.copy(saving = false, message = CameraMessage.SAVE_FAILED) }
    }

    /** Captured JPEG frame. Closes [image]. */
    fun onCaptured(image: ImageProxy) {
        val takenAt = System.currentTimeMillis()
        val liveAtShot = lastLiveFiscal?.takeIf { takenAt - it.second < LIVE_QR_MAX_AGE_MS }?.first
        viewModelScope.launch {
            try {
                val bitmap = withContext(Dispatchers.Default) { image.use { toUprightBitmap(it) } }
                // QR on the photo itself takes priority; fall back to what the live preview saw.
                val qr = liveAtShot?.let { qrScanner.scan(bitmap).firstNotNullOfOrNull { FiscalQr.parse(it) } ?: it }
                    ?: qrScanner.scanThorough(bitmap) { FiscalQr.parse(it) != null }?.let { FiscalQr.parse(it) }
                val result = repository.savePhoto(_state.value.receiptId, bitmap, takenAt, qr, ReceiptSource.CAMERA)
                bitmap.recycle()
                val gotQr = result.outcome != PhotoOutcome.NEW_NO_QR && result.outcome != PhotoOutcome.ADDED
                _state.update {
                    it.copy(
                        receiptId = result.receiptId,
                        photosThisSession = it.photosThisSession + 1,
                        saving = false,
                        message = messageFor(result.outcome),
                        // New receipt with a QR: nothing more to do here, back to the main screen.
                        exit = if (!addPhotosMode && gotQr) {
                            CameraExit(if (result.outcome == PhotoOutcome.DUPLICATE) ScanResult.DUPLICATE else ScanResult.SAVED)
                        } else {
                            it.exit
                        },
                    )
                }
            } catch (e: Exception) {
                Log.e(TAG, "Saving photo failed", e)
                onCaptureFailed()
            }
        }
    }

    /**
     * Imports images from the gallery (copies; the gallery is not changed).
     * New-receipt mode: images form one receipt until an image with a different fiscal QR starts the next one.
     */
    fun importFromGallery(uris: List<Uri>) {
        if (uris.isEmpty()) return
        _state.update { it.copy(importing = true) }
        viewModelScope.launch {
            val r = importGalleryImages(repository, qrScanner, uris, _state.value.receiptId, addPhotosMode)
            val sessionId = r.receiptId
            val touched = r.touched
            val failed = r.failed
            _state.update {
                it.copy(
                    importing = false,
                    receiptId = sessionId ?: it.receiptId,
                    message = if (failed > 0) CameraMessage.IMPORT_FAILED else it.message,
                    exit = when {
                        failed == uris.size -> it.exit
                        addPhotosMode -> CameraExit(null)
                        touched.size == 1 -> CameraExit(ScanResult.IMPORTED)
                        else -> CameraExit(ScanResult.IMPORTED_SEVERAL)
                    },
                )
            }
        }
    }

    fun close() {
        val s = _state.value
        if (s.photosThisSession > 0) s.receiptId?.let { repository.readNow(it) }
        _state.update {
            it.copy(exit = CameraExit(if (!addPhotosMode && it.photosThisSession > 0) ScanResult.NO_QR else null))
        }
    }

    fun messageShown() = _state.update { it.copy(message = null) }

    override fun onCleared() = qrScanner.close()

    private fun messageFor(outcome: PhotoOutcome) = when (outcome) {
        PhotoOutcome.NEW_WITH_QR -> null
        PhotoOutcome.NEW_NO_QR -> CameraMessage.SAVED_NO_QR
        PhotoOutcome.ADDED -> CameraMessage.PHOTO_ADDED
        PhotoOutcome.QR_ADDED -> CameraMessage.QR_ADDED
        PhotoOutcome.DUPLICATE -> CameraMessage.DUPLICATE
    }

    private fun toUprightBitmap(image: ImageProxy): Bitmap {
        val src = image.toBitmap()
        val rotation = image.imageInfo.rotationDegrees
        val longest = max(src.width, src.height)
        val scale = if (longest > PhotoStore.MAX_SIDE) PhotoStore.MAX_SIDE.toFloat() / longest else 1f
        if (rotation == 0 && scale == 1f) return src
        val m = Matrix().apply {
            if (scale != 1f) postScale(scale, scale)
            if (rotation != 0) postRotate(rotation.toFloat())
        }
        val out = Bitmap.createBitmap(src, 0, 0, src.width, src.height, m, true)
        if (out !== src) src.recycle()
        return out
    }

    private companion object {
        const val TAG = "CameraViewModel"
        const val LIVE_QR_MAX_AGE_MS = 1500L

        /** Same fiscal QR in two consecutive frames (~0.1 s) triggers the auto shot. */
        const val STABLE_FRAMES_FOR_AUTO = 2
    }
}


/** What a gallery import did: the last receipt, every receipt touched, how many images failed. */
data class GalleryImportResult(val receiptId: Long?, val touched: Set<Long>, val failed: Int) {
    /** For the message on the home screen; null if nothing was imported. */
    fun scanResult(): ScanResult? = when {
        touched.isEmpty() -> null
        touched.size == 1 -> ScanResult.IMPORTED
        else -> ScanResult.IMPORTED_SEVERAL
    }
}

/**
 * Copies images from the gallery into receipts (the gallery is not changed). New-receipt mode:
 * images form one receipt until an image with a different fiscal QR starts the next one.
 * Used by the camera and directly by the Expenses screen (no camera in between).
 */
suspend fun importGalleryImages(
    repository: CaptureRepository,
    qrScanner: QrScanner,
    uris: List<Uri>,
    startReceiptId: Long? = null,
    addPhotosMode: Boolean = false,
): GalleryImportResult {
    var sessionId: Long? = startReceiptId
    var sessionQr: String? = null
    val touched = linkedSetOf<Long>()
    var failed = 0
    for (uri in uris) {
        try {
            val bitmap = withContext(Dispatchers.IO) { repository.photoStore.decodeForImport(uri) }
            val qr = qrScanner.scanThorough(bitmap) { FiscalQr.parse(it) != null }?.let { FiscalQr.parse(it) }
            if (!addPhotosMode && qr != null && sessionQr != null && qr != sessionQr) sessionId = null
            val result = repository.savePhoto(sessionId, bitmap, System.currentTimeMillis(), qr, ReceiptSource.GALLERY)
            bitmap.recycle()
            sessionId = result.receiptId
            if (qr != null) sessionQr = qr
            touched += result.receiptId
        } catch (e: Exception) {
            Log.e("GalleryImport", "Import failed for $uri", e)
            failed++
        }
    }
    return GalleryImportResult(sessionId, touched, failed)
}
