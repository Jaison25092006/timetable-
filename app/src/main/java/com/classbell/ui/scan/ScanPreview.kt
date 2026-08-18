package com.classbell.ui.scan

import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.classbell.ocr.ImagePrep
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Thumbnail of the picked image, rotated live so the user can see what the OCR
 * will see. Deliberately no image-loading library: one bitmap, decoded once.
 */
@Composable
fun ScanPreview(
    uri: Uri,
    rotation: Float,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var bitmap by remember(uri) { mutableStateOf<Bitmap?>(null) }
    var failed by remember(uri) { mutableStateOf(false) }

    LaunchedEffect(uri) {
        val loaded = withContext(Dispatchers.IO) {
            // Preview only — never contrast-boosted, so the user judges the
            // original rather than a processed version.
            ImagePrep.load(context, uri, boostContrast = false)
        }
        if (loaded == null) failed = true else bitmap = loaded
    }

    DisposableEffect(uri) {
        onDispose { bitmap?.takeIf { !it.isRecycled }?.recycle() }
    }

    val current = bitmap
    when {
        failed -> Text(
            "Couldn't open that image.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.error,
            modifier = Modifier.padding(24.dp)
        )

        current == null -> CircularProgressIndicator(Modifier.padding(32.dp))

        else -> Image(
            bitmap = current.asImageBitmap(),
            contentDescription = "Selected timetable image",
            contentScale = ContentScale.Fit,
            modifier = modifier
                .fillMaxWidth()
                .padding(8.dp)
                .graphicsLayer { rotationZ = rotation }
        )
    }
}
