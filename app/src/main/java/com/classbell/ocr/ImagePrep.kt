package com.classbell.ocr

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.net.Uri
import android.util.Log
import androidx.exifinterface.media.ExifInterface
import java.io.InputStream

/**
 * Gets a photo into the shape ML Kit likes: upright, not absurdly large, and
 * optionally flattened to high-contrast greyscale.
 */
object ImagePrep {

    private const val TAG = "ClassBell/ImagePrep"

    /**
     * Cap on the long edge. Large enough that small printed text survives,
     * small enough that a 108MP phone photo does not blow the heap. ML Kit gains
     * nothing from more pixels than this on a page-sized subject.
     */
    private const val MAX_DIMENSION = 2400

    /** Loads, corrects orientation, downsamples, and optionally boosts contrast. */
    fun load(context: Context, uri: Uri, boostContrast: Boolean): Bitmap? {
        val bitmap = decodeSampled(context, uri) ?: return null
        val upright = applyExifRotation(context, uri, bitmap)
        return if (boostContrast) toHighContrastGray(upright) else upright
    }

    /**
     * Two-pass decode: read the bounds first so a huge image is subsampled while
     * being read rather than after, which is the difference between a 4 MB
     * allocation and an OutOfMemoryError.
     */
    private fun decodeSampled(context: Context, uri: Uri): Bitmap? = try {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        openStream(context, uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }

        val longest = maxOf(bounds.outWidth, bounds.outHeight)
        var sample = 1
        while (longest / sample > MAX_DIMENSION) sample *= 2

        val options = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        openStream(context, uri)?.use { BitmapFactory.decodeStream(it, null, options) }
    } catch (e: Exception) {
        Log.e(TAG, "Could not decode $uri", e)
        null
    }

    private fun openStream(context: Context, uri: Uri): InputStream? =
        runCatching { context.contentResolver.openInputStream(uri) }.getOrNull()

    /**
     * Camera photos are usually stored landscape with an orientation tag rather
     * than physically rotated. ML Kit reads pixels, not tags, so text in a
     * "portrait" photo would arrive sideways and recognise terribly.
     */
    private fun applyExifRotation(context: Context, uri: Uri, bitmap: Bitmap): Bitmap {
        val degrees = runCatching {
            openStream(context, uri)?.use { stream ->
                when (
                    ExifInterface(stream).getAttributeInt(
                        ExifInterface.TAG_ORIENTATION,
                        ExifInterface.ORIENTATION_NORMAL
                    )
                ) {
                    ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                    ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                    ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                    else -> 0f
                }
            } ?: 0f
        }.getOrDefault(0f)

        return if (degrees == 0f) bitmap else rotate(bitmap, degrees)
    }

    /** Used by the EXIF fix and by the manual rotate button in the scan flow. */
    fun rotate(bitmap: Bitmap, degrees: Float): Bitmap {
        if (degrees % 360f == 0f) return bitmap
        val matrix = Matrix().apply { postRotate(degrees) }
        val rotated = Bitmap.createBitmap(
            bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true
        )
        if (rotated != bitmap) bitmap.recycle()
        return rotated
    }

    /**
     * Desaturate, then stretch contrast around the midpoint.
     *
     * Photographed timetables are usually a grey-on-white printout shot under a
     * classroom light, so the ink sits in a narrow band. Pushing that band apart
     * markedly improves recognition of thin type; the trade-off is that a
     * shadowed corner can crush to black, which is why it is a toggle and not
     * always-on.
     */
    fun toHighContrastGray(source: Bitmap, contrast: Float = 1.7f): Bitmap {
        val output = Bitmap.createBitmap(source.width, source.height, Bitmap.Config.ARGB_8888)

        val grayscale = ColorMatrix().apply { setSaturation(0f) }
        // Pivot the contrast around 128 so mid-greys stay put.
        val translate = (-0.5f * contrast + 0.5f) * 255f
        val contrastMatrix = ColorMatrix(
            floatArrayOf(
                contrast, 0f, 0f, 0f, translate,
                0f, contrast, 0f, 0f, translate,
                0f, 0f, contrast, 0f, translate,
                0f, 0f, 0f, 1f, 0f
            )
        )
        grayscale.postConcat(contrastMatrix)

        Canvas(output).drawBitmap(
            source,
            0f,
            0f,
            Paint().apply { colorFilter = ColorMatrixColorFilter(grayscale) }
        )
        if (source != output) source.recycle()
        return output
    }
}
