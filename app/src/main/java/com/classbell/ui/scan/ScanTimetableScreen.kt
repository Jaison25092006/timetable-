package com.classbell.ui.scan

import android.content.Context
import android.media.RingtoneManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Contrast
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DocumentScanner
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Rotate90DegreesCw
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.classbell.alarm.AlarmScheduler
import com.classbell.data.ServiceLocator
import com.classbell.data.model.ClassType
import com.classbell.data.model.DayOfWeek
import com.classbell.data.model.Periods
import com.classbell.data.model.TimetableInfo
import com.classbell.ocr.GridReconstructor
import com.classbell.ocr.OcrRunner
import com.classbell.ui.TIME_FMT
import com.classbell.ui.components.EmptyState
import com.classbell.ui.theme.DepthBackground
import com.classbell.ui.theme.DepthLevel
import com.classbell.ui.theme.depthShadow
import com.classbell.ui.theme.entranceAnimation
import com.classbell.ui.theme.glassSurface
import com.classbell.ui.theme.subjectPalette
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.time.LocalTime

/**
 * Scan a photographed timetable into a new timetable.
 *
 * The review step is deliberately unskippable: on-device OCR of a dense grid
 * *will* misread something, and these rows become alarms. Nothing is written to
 * the database until the user presses Confirm.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ScanTimetableScreen(
    onBack: () -> Unit,
    onSaved: (Long) -> Unit,
    onManualEntry: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    var stage by remember { mutableStateOf<ScanStage>(ScanStage.Choose) }

    // Review state
    var rows by remember { mutableStateOf<List<ScanRow>>(emptyList()) }
    var name by remember { mutableStateOf("Scanned timetable") }
    var periodStarts by remember { mutableStateOf(Periods.DEFAULT_STARTS) }
    var soundUri by remember { mutableStateOf<String?>(null) }
    var alarmsEnabled by remember { mutableStateOf(true) }
    var editing by remember { mutableStateOf<ScanRow?>(null) }
    var addingCell by remember { mutableStateOf(false) }
    var showPeriods by remember { mutableStateOf(false) }

    /* ---------------- image sources ---------------- */

    // Photo Picker: no storage permission at all, on any API level.
    val pickImage = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) stage = ScanStage.Prepared(uri, 0f, boostContrast = false)
    }

    // The system camera app writes into our cache via FileProvider. Using the
    // camera *app* rather than CameraX is what keeps this permission-free: we
    // never touch the camera hardware ourselves.
    var pendingPhotoUri by remember { mutableStateOf<Uri?>(null) }
    val takePicture = rememberLauncherForActivityResult(
        ActivityResultContracts.TakePicture()
    ) { success ->
        val uri = pendingPhotoUri
        if (success && uri != null) stage = ScanStage.Prepared(uri, 0f, boostContrast = false)
    }

    val ringtonePicker = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val picked = result.data?.getParcelableExtra<Uri>(
            RingtoneManager.EXTRA_RINGTONE_PICKED_URI
        )
        soundUri = picked?.toString()
    }

    /* ---------------- OCR ---------------- */

    fun runOcr(uri: Uri, rotation: Float, boost: Boolean) {
        stage = ScanStage.Working(uri)
        scope.launch {
            val result = withContext(Dispatchers.Default) {
                runCatching {
                    val bitmap = com.classbell.ocr.ImagePrep.load(context, uri, boost)
                        ?.let { if (rotation != 0f) com.classbell.ocr.ImagePrep.rotate(it, rotation) else it }
                    if (bitmap == null) {
                        null
                    } else {
                        try {
                            GridReconstructor.reconstruct(OcrRunner.recognize(bitmap))
                        } finally {
                            if (!bitmap.isRecycled) bitmap.recycle()
                        }
                    }
                }.getOrNull()
            }

            stage = when {
                result == null -> ScanStage.Failed(null)
                !result.isUsable -> ScanStage.Failed(result.diagnostics)
                else -> {
                    rows = result.toScanRows()
                    ScanStage.Review(rows, result.diagnostics)
                }
            }
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = { Text("Scan timetable") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                }
            )
        }
    ) { innerPadding ->
        DepthBackground(Modifier.fillMaxSize()) {
            AnimatedContent(
                targetState = stage::class,
                transitionSpec = { fadeIn(tween(220)) togetherWith fadeOut(tween(160)) },
                label = "scanStage",
                modifier = Modifier.padding(innerPadding)
            ) { _ ->
                when (val current = stage) {
                    is ScanStage.Choose -> ChooseSourceStep(
                        onCamera = {
                            val uri = createPhotoUri(context)
                            pendingPhotoUri = uri
                            takePicture.launch(uri)
                        },
                        onGallery = {
                            pickImage.launch(
                                PickVisualMediaRequest(
                                    ActivityResultContracts.PickVisualMedia.ImageOnly
                                )
                            )
                        },
                        onManualEntry = onManualEntry
                    )

                    is ScanStage.Prepared -> PrepareStep(
                        stage = current,
                        onRotate = {
                            stage = current.copy(rotation = (current.rotation + 90f) % 360f)
                        },
                        onToggleContrast = {
                            stage = current.copy(boostContrast = !current.boostContrast)
                        },
                        onRetake = { stage = ScanStage.Choose },
                        onRecognise = {
                            runOcr(current.uri, current.rotation, current.boostContrast)
                        }
                    )

                    is ScanStage.Working -> WorkingStep()

                    is ScanStage.Failed -> FailedStep(
                        diagnostics = current.diagnostics,
                        onRetry = { stage = ScanStage.Choose },
                        onManualEntry = onManualEntry
                    )

                    is ScanStage.Review -> ReviewStep(
                        rows = rows,
                        diagnostics = current.diagnostics,
                        name = name,
                        onNameChange = { name = it },
                        periodStarts = periodStarts,
                        soundUri = soundUri,
                        alarmsEnabled = alarmsEnabled,
                        onToggleAlarms = { alarmsEnabled = it },
                        onEditRow = { editing = it },
                        onDeleteRow = { row -> rows = rows.filterNot { it.key == row.key } },
                        onAddRow = { addingCell = true },
                        onEditPeriods = { showPeriods = true },
                        onPickSound = { ringtonePicker.launch(ringtonePickerIntent(context, soundUri)) },
                        onClearSound = { soundUri = null },
                        onRescan = { stage = ScanStage.Choose },
                        onConfirm = {
                            val valid = rows.filter { it.course.isNotBlank() }
                            if (valid.isEmpty()) {
                                scope.launch {
                                    snackbarHostState.showSnackbar("Nothing to save yet")
                                }
                            } else {
                                scope.launch {
                                    val repo = ServiceLocator.repository(context)
                                    val id = repo.insertFull(
                                        TimetableInfo(
                                            name = name.trim().ifBlank { "Scanned timetable" },
                                            ownerLabel = "Scanned",
                                            colorSeed = name.hashCode(),
                                            alarmsEnabled = alarmsEnabled,
                                            periodStarts = periodStarts,
                                            soundUri = soundUri
                                        ),
                                        valid.map { it.toSlot(0L) }
                                    )
                                    // Alarms only exist once the user has confirmed.
                                    AlarmScheduler.rescheduleInBackground(context)
                                    snackbarHostState.showSnackbar(
                                        "Saved ${valid.size} classes"
                                    )
                                    onSaved(id)
                                }
                            }
                        }
                    )
                }
            }
        }
    }

    editing?.let { row ->
        CellEditDialog(
            row = row,
            existingKeys = rows.map { it.key }.toSet(),
            periodStarts = periodStarts,
            onDismiss = { editing = null },
            onSave = { updated ->
                editing = null
                rows = rows.map { if (it.key == row.key) updated else it }
                    .sortedWith(compareBy({ it.day.ordinal }, { it.hour }))
            }
        )
    }

    if (addingCell) {
        val firstFree = firstFreeSlot(rows)
        CellEditDialog(
            row = ScanRow(firstFree.first, firstFree.second, "", "", ""),
            existingKeys = rows.map { it.key }.toSet(),
            periodStarts = periodStarts,
            onDismiss = { addingCell = false },
            onSave = { added ->
                addingCell = false
                rows = (rows + added).sortedWith(compareBy({ it.day.ordinal }, { it.hour }))
            }
        )
    }

    if (showPeriods) {
        PeriodTimesDialog(
            starts = periodStarts,
            onDismiss = { showPeriods = false },
            onSave = { periodStarts = it; showPeriods = false }
        )
    }

    // Keep the review stage's snapshot in step with edits.
    LaunchedEffect(rows) {
        val current = stage
        if (current is ScanStage.Review) stage = current.copy(rows = rows)
    }
}

/* ------------------------------------------------------------------ */
/*  Steps                                                             */
/* ------------------------------------------------------------------ */

@Composable
private fun ChooseSourceStep(
    onCamera: () -> Unit,
    onGallery: () -> Unit,
    onManualEntry: () -> Unit
) {
    Column(
        Modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        EmptyState(
            icon = Icons.Filled.DocumentScanner,
            title = "Scan a timetable",
            message = "Photograph the printed grid, or pick a screenshot. Everything is read " +
                "on this phone — no upload, no account, works offline."
        )
        Spacer(Modifier.height(8.dp))
        Button(onClick = onCamera, modifier = Modifier.fillMaxWidth()) {
            Icon(Icons.Filled.CameraAlt, null, Modifier.size(20.dp))
            Spacer(Modifier.width(10.dp))
            Text("Take a photo")
        }
        Spacer(Modifier.height(10.dp))
        OutlinedButton(onClick = onGallery, modifier = Modifier.fillMaxWidth()) {
            Icon(Icons.Filled.PhotoLibrary, null, Modifier.size(20.dp))
            Spacer(Modifier.width(10.dp))
            Text("Pick from gallery")
        }
        Spacer(Modifier.height(18.dp))
        TextButton(onClick = onManualEntry) { Text("Enter it manually instead") }
    }
}

@Composable
private fun PrepareStep(
    stage: ScanStage.Prepared,
    onRotate: () -> Unit,
    onToggleContrast: () -> Unit,
    onRetake: () -> Unit,
    onRecognise: () -> Unit
) {
    Column(
        Modifier.fillMaxSize().padding(20.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .heightIn(min = 200.dp, max = 420.dp)
                .depthShadow(DepthLevel.RAISED, RoundedCornerShape(24.dp))
                .glassSurface(RoundedCornerShape(24.dp)),
            contentAlignment = Alignment.Center
        ) {
            ScanPreview(uri = stage.uri, rotation = stage.rotation)
        }

        Spacer(Modifier.height(18.dp))
        Text(
            "Straighten it up if needed. High contrast helps with faint printing, " +
                "but can crush a shadowed corner.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(12.dp))

        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            AssistChip(
                onClick = onRotate,
                label = { Text("Rotate") },
                leadingIcon = {
                    Icon(Icons.Filled.Rotate90DegreesCw, null, Modifier.size(18.dp))
                }
            )
            FilterChip(
                selected = stage.boostContrast,
                onClick = onToggleContrast,
                label = { Text("High contrast") },
                leadingIcon = { Icon(Icons.Filled.Contrast, null, Modifier.size(18.dp)) }
            )
        }

        Spacer(Modifier.height(20.dp))
        Button(onClick = onRecognise, modifier = Modifier.fillMaxWidth()) {
            Icon(Icons.Filled.DocumentScanner, null, Modifier.size(20.dp))
            Spacer(Modifier.width(10.dp))
            Text("Read the timetable")
        }
        Spacer(Modifier.height(8.dp))
        TextButton(onClick = onRetake) { Text("Choose a different image") }
    }
}

@Composable
private fun WorkingStep() {
    Column(
        Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        CircularProgressIndicator()
        Spacer(Modifier.height(20.dp))
        Text("Reading the grid…", style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(6.dp))
        Text(
            "On-device — nothing leaves your phone.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun FailedStep(
    diagnostics: GridReconstructor.Diagnostics?,
    onRetry: () -> Unit,
    onManualEntry: () -> Unit
) {
    Column(
        Modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        EmptyState(
            icon = Icons.Filled.Warning,
            title = "Couldn't read that grid",
            message = buildString {
                append(diagnostics?.message ?: "No text was recognised in that image.")
                append("\n\nTry again with the sheet flat and evenly lit, the whole table in ")
                append("frame, and the camera square on rather than at an angle.")
            }
        )
        Button(onClick = onRetry, modifier = Modifier.fillMaxWidth()) {
            Icon(Icons.Filled.Refresh, null, Modifier.size(20.dp))
            Spacer(Modifier.width(10.dp))
            Text("Try another photo")
        }
        Spacer(Modifier.height(10.dp))
        OutlinedButton(onClick = onManualEntry, modifier = Modifier.fillMaxWidth()) {
            Text("Enter it manually")
        }
    }
}

/* ------------------------------------------------------------------ */
/*  Review                                                            */
/* ------------------------------------------------------------------ */

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ReviewStep(
    rows: List<ScanRow>,
    diagnostics: GridReconstructor.Diagnostics,
    name: String,
    onNameChange: (String) -> Unit,
    periodStarts: Map<Int, LocalTime>,
    soundUri: String?,
    alarmsEnabled: Boolean,
    onToggleAlarms: (Boolean) -> Unit,
    onEditRow: (ScanRow) -> Unit,
    onDeleteRow: (ScanRow) -> Unit,
    onAddRow: () -> Unit,
    onEditPeriods: () -> Unit,
    onPickSound: () -> Unit,
    onClearSound: () -> Unit,
    onRescan: () -> Unit,
    onConfirm: () -> Unit
) {
    val flagged = rows.count { it.flagged }

    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            Column(
                Modifier
                    .fillMaxWidth()
                    .depthShadow(DepthLevel.RAISED, RoundedCornerShape(22.dp))
                    .glassSurface(RoundedCornerShape(22.dp))
                    .padding(16.dp)
                    .entranceAnimation(0)
            ) {
                Text(
                    "Check before saving",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = diagnostics.message +
                        if (flagged > 0) {
                            " $flagged cell${if (flagged == 1) "" else "s"} had no course code — " +
                                "those are marked below."
                        } else {
                            ""
                        },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(
                    value = name,
                    onValueChange = onNameChange,
                    label = { Text("Timetable name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }

        item {
            Column(
                Modifier
                    .fillMaxWidth()
                    .depthShadow(DepthLevel.RESTING, RoundedCornerShape(20.dp))
                    .glassSurface(RoundedCornerShape(20.dp))
                    .padding(16.dp)
                    .entranceAnimation(1)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.Schedule, null, Modifier.size(20.dp))
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text("Period times", style = MaterialTheme.typography.bodyLarge)
                        Text(
                            "H1 ${periodStarts[1]?.format(TIME_FMT)} · " +
                                "H2 ${periodStarts[2]?.format(TIME_FMT)} · …",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    TextButton(onClick = onEditPeriods) { Text("Edit") }
                }

                Spacer(Modifier.height(8.dp))

                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.VolumeUp, null, Modifier.size(20.dp))
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text("Alert sound", style = MaterialTheme.typography.bodyLarge)
                        Text(
                            text = soundUri?.let { "Custom sound" }
                                ?: "Use the lecture/lab profiles",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (soundUri != null) {
                        TextButton(onClick = onClearSound) { Text("Clear") }
                    }
                    TextButton(onClick = onPickSound) { Text("Choose") }
                }

                Spacer(Modifier.height(8.dp))

                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Turn alarms on", style = MaterialTheme.typography.bodyLarge)
                        Text(
                            "Schedules notifications as soon as you confirm",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(checked = alarmsEnabled, onCheckedChange = onToggleAlarms)
                }
            }
        }

        item {
            Row(
                Modifier.fillMaxWidth().padding(top = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "${rows.size} classes found",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.weight(1f))
                AssistChip(
                    onClick = onAddRow,
                    label = { Text("Add cell") },
                    leadingIcon = { Icon(Icons.Filled.Add, null, Modifier.size(18.dp)) }
                )
            }
        }

        items(rows, key = { it.key }) { row ->
            ReviewRowCard(
                row = row,
                startLabel = periodStarts[row.hour]?.format(TIME_FMT) ?: "--:--",
                onEdit = { onEditRow(row) },
                onDelete = { onDeleteRow(row) }
            )
        }

        item {
            Spacer(Modifier.height(8.dp))
            Button(onClick = onConfirm, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Filled.Check, null, Modifier.size(20.dp))
                Spacer(Modifier.width(10.dp))
                Text("Confirm and save")
            }
            Spacer(Modifier.height(8.dp))
            OutlinedButton(onClick = onRescan, modifier = Modifier.fillMaxWidth()) {
                Text("Scan a different photo")
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun ReviewRowCard(
    row: ScanRow,
    startLabel: String,
    onEdit: () -> Unit,
    onDelete: () -> Unit
) {
    val palette = subjectPalette(row.course.ifBlank { "unknown" })

    Row(
        Modifier
            .fillMaxWidth()
            .depthShadow(DepthLevel.RESTING, RoundedCornerShape(18.dp), accent = palette.accent)
            .glassSurface(
                RoundedCornerShape(18.dp),
                tint = palette.container,
                accent = palette.accent
            )
            .padding(start = 14.dp, top = 12.dp, bottom = 12.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.width(58.dp)) {
            Text(
                "${row.day.shortLabel} H${row.hour}",
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
                color = palette.onContainer
            )
            Text(
                startLabel,
                style = MaterialTheme.typography.labelSmall,
                color = palette.onContainer.copy(alpha = 0.75f)
            )
        }
        Spacer(Modifier.width(8.dp))
        Column(Modifier.weight(1f)) {
            Text(
                row.course.ifBlank { "(empty)" },
                style = MaterialTheme.typography.bodyLarge,
                color = palette.onContainer
            )
            val detail = listOf(row.batch, row.room).filter { it.isNotBlank() }
            if (detail.isNotEmpty()) {
                Text(
                    detail.joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.onContainer.copy(alpha = 0.8f)
                )
            }
            if (row.flagged) {
                Spacer(Modifier.height(4.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        Icons.Filled.Warning,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(14.dp)
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(
                        "No course code recognised — check this one",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
        }
        TextButton(onClick = onEdit) { Text("Edit") }
        IconButton(onClick = onDelete) {
            Icon(Icons.Filled.Delete, contentDescription = "Remove", Modifier.size(18.dp))
        }
    }
}

/* ------------------------------------------------------------------ */
/*  Dialogs                                                           */
/* ------------------------------------------------------------------ */

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CellEditDialog(
    row: ScanRow,
    existingKeys: Set<String>,
    periodStarts: Map<Int, LocalTime>,
    onDismiss: () -> Unit,
    onSave: (ScanRow) -> Unit
) {
    var day by remember(row) { mutableStateOf(row.day) }
    var hour by remember(row) { mutableStateOf(row.hour) }
    var course by remember(row) { mutableStateOf(row.course) }
    var batch by remember(row) { mutableStateOf(row.batch) }
    var room by remember(row) { mutableStateOf(row.room) }
    var type by remember(row) { mutableStateOf(row.type) }

    val newKey = "${day.name}-$hour"
    val clash = newKey != row.key && newKey in existingKeys

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (row.course.isBlank()) "Add class" else "Edit class") },
        text = {
            Column(Modifier.heightIn(max = 460.dp)) {
                Text("Day", style = MaterialTheme.typography.labelLarge)
                Spacer(Modifier.height(6.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    (DayOfWeek.WEEKDAYS + DayOfWeek.SAT).forEach { candidate ->
                        FilterChip(
                            selected = candidate == day,
                            onClick = { day = candidate },
                            label = { Text(candidate.shortLabel) }
                        )
                    }
                }

                Spacer(Modifier.height(12.dp))
                Text("Hour", style = MaterialTheme.typography.labelLarge)
                Spacer(Modifier.height(6.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Periods.HOURS.forEach { candidate ->
                        FilterChip(
                            selected = candidate == hour,
                            onClick = { hour = candidate },
                            label = { Text("H$candidate") }
                        )
                    }
                }
                Text(
                    "Starts ${periodStarts[hour]?.format(TIME_FMT) ?: "--:--"}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                if (clash) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "That slot already has a class.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }

                Spacer(Modifier.height(12.dp))
                OutlinedTextField(
                    value = course,
                    onValueChange = { course = it },
                    label = { Text("Course") },
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = batch,
                    onValueChange = { batch = it },
                    label = { Text("Batch") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = room,
                    onValueChange = { room = it },
                    label = { Text("Room") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                Spacer(Modifier.height(12.dp))
                Text("Alert profile", style = MaterialTheme.typography.labelLarge)
                Spacer(Modifier.height(6.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    ClassType.entries.forEach { candidate ->
                        FilterChip(
                            selected = candidate == type,
                            onClick = { type = candidate },
                            label = { Text(candidate.label) }
                        )
                    }
                }

                if (row.rawText.isNotBlank()) {
                    Spacer(Modifier.height(12.dp))
                    Text(
                        "OCR read:",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        row.rawText,
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = FontFamily.Monospace,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = course.isNotBlank() && !clash,
                onClick = {
                    onSave(
                        row.copy(
                            day = day,
                            hour = hour,
                            course = course,
                            batch = batch,
                            room = room,
                            type = type,
                            // Once a human has touched it, it is no longer suspect.
                            flagged = false
                        )
                    )
                }
            ) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@Composable
private fun PeriodTimesDialog(
    starts: Map<Int, LocalTime>,
    onDismiss: () -> Unit,
    onSave: (Map<Int, LocalTime>) -> Unit
) {
    // Text form so partial typing ("08:") does not fight the user.
    var drafts by remember(starts) {
        mutableStateOf(
            Periods.HOURS.associateWith { hour ->
                starts[hour]?.let { "%02d:%02d".format(it.hour, it.minute) } ?: ""
            }
        )
    }

    val parsed = drafts.mapValues { (_, text) -> parseTimeOrNull(text) }
    val allValid = parsed.values.all { it != null }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Period start times") },
        text = {
            LazyColumn(Modifier.heightIn(max = 420.dp)) {
                item {
                    Text(
                        "These are almost never printed on the timetable, so they default to " +
                            "the app's usual values. Adjust if your college differs.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(12.dp))
                }
                items(Periods.HOURS) { hour ->
                    Row(
                        Modifier.fillMaxWidth().padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("H$hour", Modifier.width(44.dp))
                        OutlinedTextField(
                            value = drafts[hour].orEmpty(),
                            onValueChange = { drafts = drafts + (hour to it) },
                            singleLine = true,
                            isError = parsed[hour] == null,
                            placeholder = { Text("HH:mm") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = allValid,
                onClick = { onSave(parsed.mapValues { it.value!! }) }
            ) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

/* ------------------------------------------------------------------ */
/*  Helpers                                                           */
/* ------------------------------------------------------------------ */

private fun parseTimeOrNull(text: String): LocalTime? {
    val parts = text.trim().split(':')
    if (parts.size != 2) return null
    val h = parts[0].toIntOrNull() ?: return null
    val m = parts[1].toIntOrNull() ?: return null
    return runCatching { LocalTime.of(h, m) }.getOrNull()
}

private fun firstFreeSlot(rows: List<ScanRow>): Pair<DayOfWeek, Int> {
    val taken = rows.map { it.key }.toSet()
    DayOfWeek.WEEKDAYS.forEach { day ->
        Periods.HOURS.forEach { hour ->
            if ("${day.name}-$hour" !in taken) return day to hour
        }
    }
    return DayOfWeek.MON to 1
}

/** A cache file the system camera app can write into, shared via our FileProvider. */
private fun createPhotoUri(context: Context): Uri {
    val dir = File(context.cacheDir, "shared").apply { mkdirs() }
    val file = File(dir, "scan_${System.currentTimeMillis()}.jpg")
    return androidx.core.content.FileProvider.getUriForFile(
        context,
        "${context.packageName}.fileprovider",
        file
    )
}

private fun ringtonePickerIntent(context: Context, current: String?) =
    android.content.Intent(RingtoneManager.ACTION_RINGTONE_PICKER).apply {
        putExtra(
            RingtoneManager.EXTRA_RINGTONE_TYPE,
            RingtoneManager.TYPE_NOTIFICATION or RingtoneManager.TYPE_RINGTONE
        )
        putExtra(RingtoneManager.EXTRA_RINGTONE_TITLE, "Alert sound")
        putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_SILENT, true)
        putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_DEFAULT, true)
        putExtra(
            RingtoneManager.EXTRA_RINGTONE_EXISTING_URI,
            current?.let { Uri.parse(it) }
                ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
        )
    }
