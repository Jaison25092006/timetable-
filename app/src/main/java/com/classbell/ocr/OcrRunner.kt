package com.classbell.ocr

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.util.Log
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * A recognised line of text and where it sits on the page.
 *
 * The *position* is the whole point: a timetable is a table, and you cannot
 * rebuild a table from a bag of strings. Every downstream step keys off these
 * boxes rather than reading order, which OCR gets wrong on grids constantly.
 */
data class OcrLine(
    val text: String,
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int
) {
    val centerX: Int get() = (left + right) / 2
    val centerY: Int get() = (top + bottom) / 2
    val height: Int get() = bottom - top
    val width: Int get() = right - left
}

/** Everything one recognition pass produced. */
data class OcrResult(
    val lines: List<OcrLine>,
    val imageWidth: Int,
    val imageHeight: Int
) {
    val isEmpty: Boolean get() = lines.isEmpty()
}

/**
 * ML Kit Text Recognition v2, on-device.
 *
 * The bundled Latin model ships inside the APK, so the first scan works with the
 * phone in aeroplane mode — no download, no API key, no per-request cost, and
 * nothing about the user's timetable ever leaves the device.
 */
object OcrRunner {

    private const val TAG = "ClassBell/OCR"

    private val recognizer by lazy {
        TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
    }

    /**
     * Recognises [bitmap]. The caller is expected to have already rotated and
     * (optionally) contrast-boosted it — see [ImagePrep].
     */
    suspend fun recognize(bitmap: Bitmap): OcrResult {
        val image = InputImage.fromBitmap(bitmap, 0)
        val text = suspendCancellableCoroutine { continuation ->
            recognizer.process(image)
                .addOnSuccessListener { continuation.resume(it) }
                .addOnFailureListener { continuation.resumeWithException(it) }
        }

        // Flatten to *lines* rather than blocks: ML Kit's blocks happily merge two
        // adjacent grid cells into one paragraph, which would destroy the column
        // assignment. Lines are the smallest unit that still keeps words together.
        val lines = buildList {
            text.textBlocks.forEach { block ->
                block.lines.forEach { line ->
                    val box = line.boundingBox ?: return@forEach
                    val content = line.text.trim()
                    if (content.isNotEmpty()) {
                        add(
                            OcrLine(
                                text = content,
                                left = box.left,
                                top = box.top,
                                right = box.right,
                                bottom = box.bottom
                            )
                        )
                    }
                }
            }
        }

        Log.i(TAG, "Recognised ${lines.size} lines on ${bitmap.width}x${bitmap.height}")
        return OcrResult(lines, bitmap.width, bitmap.height)
    }

    /** Convenience: load, orient and recognise in one go. */
    suspend fun recognize(context: Context, uri: Uri, boostContrast: Boolean): OcrResult {
        val bitmap = ImagePrep.load(context, uri, boostContrast)
            ?: return OcrResult(emptyList(), 0, 0)
        return try {
            recognize(bitmap)
        } finally {
            // The bitmap can be tens of megabytes; do not wait for the GC.
            if (!bitmap.isRecycled) bitmap.recycle()
        }
    }
}
