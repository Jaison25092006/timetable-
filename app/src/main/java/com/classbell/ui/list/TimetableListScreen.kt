package com.classbell.ui.list

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DocumentScanner
import androidx.compose.material.icons.filled.DriveFileRenameOutline
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Button
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.classbell.alarm.AlarmScheduler
import com.classbell.data.TimetableRepository
import com.classbell.data.model.TimetableSummary
import com.classbell.share.TimetableShare
import com.classbell.ui.components.EmptyState
import com.classbell.ui.components.TagChip
import com.classbell.ui.theme.DepthBackground
import com.classbell.ui.theme.DepthLevel
import com.classbell.ui.theme.depthShadow
import com.classbell.ui.theme.entranceAnimation
import com.classbell.ui.theme.glassSurface
import com.classbell.ui.theme.pressDepth
import com.classbell.ui.theme.timetableAccent
import kotlinx.coroutines.launch

@Composable
fun TimetableListScreen(
    repository: TimetableRepository,
    contentPadding: PaddingValues,
    onEdit: (Long) -> Unit,
    onEditPeriodTimes: (Long) -> Unit,
    onScan: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    val summariesFlow = remember(repository) { repository.observeSummaries() }
    val summaries by summariesFlow.collectAsStateWithLifecycle(initialValue = emptyList())

    var showCreateDialog by remember { mutableStateOf(false) }
    var renameTarget by remember { mutableStateOf<TimetableSummary?>(null) }
    var deleteTarget by remember { mutableStateOf<TimetableSummary?>(null) }

    /** Any change to what is armed must be followed by a reschedule. */
    fun rearm() = AlarmScheduler.rescheduleInBackground(context)

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        floatingActionButton = {
            Column(horizontalAlignment = Alignment.End) {
                SmallFloatingActionButton(
                    onClick = onScan,
                    modifier = Modifier.padding(bottom = 12.dp)
                ) {
                    Icon(Icons.Filled.DocumentScanner, contentDescription = "Scan timetable")
                }
            ExtendedFloatingActionButton(
                onClick = { showCreateDialog = true },
                icon = { Icon(Icons.Filled.Add, contentDescription = null) },
                text = { Text("New timetable") },
                modifier = Modifier.padding(bottom = contentPadding.calculateBottomPadding())
            )
            }
        },
        containerColor = MaterialTheme.colorScheme.background
    ) { _ ->
        if (summaries.isEmpty()) {
            Box(
                modifier = Modifier.fillMaxSize().padding(contentPadding),
                contentAlignment = Alignment.Center
            ) {
                EmptyState(
                    icon = Icons.Filled.CalendarMonth,
                    title = "No timetables yet",
                    message = "Photograph your printed timetable and ClassBell will read it, " +
                        "or build one hour by hour. You can also import a code a friend sent.",
                    action = {
                        Button(onClick = onScan) {
                            Icon(Icons.Filled.DocumentScanner, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Scan a timetable")
                        }
                    }
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    start = 16.dp,
                    end = 16.dp,
                    top = contentPadding.calculateTopPadding() + 12.dp,
                    // Room for the FAB.
                    bottom = contentPadding.calculateBottomPadding() + 96.dp
                ),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                itemsIndexed(summaries, key = { _, it -> it.info.id }) { index, summary ->
                    TimetableCard(
                        summary = summary,
                        index = index,
                        onToggleAlarms = { enabled ->
                            scope.launch {
                                repository.setAlarmsEnabled(summary.info.id, enabled)
                                rearm()
                                snackbarHostState.showSnackbar(
                                    if (enabled) "Alarms on for ${summary.info.name}"
                                    else "Alarms off for ${summary.info.name}"
                                )
                            }
                        },
                        onEdit = { onEdit(summary.info.id) },
                        onRename = { renameTarget = summary },
                        onDuplicate = {
                            scope.launch {
                                repository.duplicate(summary.info.id, "${summary.info.name} copy")
                                snackbarHostState.showSnackbar("Duplicated (alarms off)")
                            }
                        },
                        onPeriodTimes = { onEditPeriodTimes(summary.info.id) },
                        onShareCode = {
                            scope.launch {
                                val full = repository.fullTimetable(summary.info.id)
                                if (full == null) {
                                    snackbarHostState.showSnackbar("Could not read that timetable")
                                } else {
                                    TimetableShare.shareCode(context, full)
                                }
                            }
                        },
                        onShareFile = {
                            scope.launch {
                                val full = repository.fullTimetable(summary.info.id)
                                if (full == null) {
                                    snackbarHostState.showSnackbar("Could not read that timetable")
                                } else {
                                    runCatching { TimetableShare.shareJsonFile(context, full) }
                                        .onFailure {
                                            snackbarHostState.showSnackbar(
                                                "Could not create the file: ${it.message}"
                                            )
                                        }
                                }
                            }
                        },
                        onDelete = { deleteTarget = summary }
                    )
                }
            }
        }
        // The scaffold's own inset is ignored on purpose: the host scaffold
        // already passes its bottom-bar padding in as `contentPadding`.
    }

    if (showCreateDialog) {
        NameDialog(
            title = "New timetable",
            confirmLabel = "Create",
            initialName = "",
            initialOwner = "",
            askOwner = true,
            onDismiss = { showCreateDialog = false },
            onConfirm = { name, owner ->
                showCreateDialog = false
                scope.launch {
                    val id = repository.createTimetable(name, owner, alarmsEnabled = false)
                    onEdit(id)
                }
            }
        )
    }

    renameTarget?.let { target ->
        NameDialog(
            title = "Rename",
            confirmLabel = "Save",
            initialName = target.info.name,
            initialOwner = target.info.ownerLabel,
            askOwner = true,
            onDismiss = { renameTarget = null },
            onConfirm = { name, owner ->
                renameTarget = null
                scope.launch {
                    repository.updateInfo(target.info.copy(name = name, ownerLabel = owner))
                    if (target.info.alarmsEnabled) rearm()
                }
            }
        )
    }

    deleteTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text("Delete \"${target.info.name}\"?") },
            text = {
                Text(
                    "Its ${target.slotCount} class${if (target.slotCount == 1) "" else "es"} " +
                        "and any alarms will be removed. This cannot be undone."
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    val name = target.info.name
                    deleteTarget = null
                    scope.launch {
                        repository.delete(target.info.id)
                        rearm()
                        snackbarHostState.showSnackbar("Deleted $name")
                    }
                }) { Text("Delete") }
            },
            dismissButton = {
                TextButton(onClick = { deleteTarget = null }) { Text("Cancel") }
            }
        )
    }
}

/* ------------------------------------------------------------------ */

@Composable
private fun TimetableCard(
    summary: TimetableSummary,
    index: Int,
    onToggleAlarms: (Boolean) -> Unit,
    onEdit: () -> Unit,
    onRename: () -> Unit,
    onDuplicate: () -> Unit,
    onPeriodTimes: () -> Unit,
    onShareCode: () -> Unit,
    onShareFile: () -> Unit,
    onDelete: () -> Unit
) {
    var menuOpen by remember { mutableStateOf(false) }
    val accent = timetableAccent(summary.info.colorSeed)

    val interactionSource = remember { MutableInteractionSource() }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .entranceAnimation(index = index)
            .pressDepth(interactionSource)
            .depthShadow(DepthLevel.RAISED, RoundedCornerShape(22.dp), accent = accent)
            .glassSurface(RoundedCornerShape(22.dp), opacity = 0.90f, accent = accent)
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = onEdit
            )
    ) {
        Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
            Box(Modifier.width(6.dp).fillMaxHeight().background(accent))

            Column(Modifier.weight(1f).padding(16.dp)) {
                Text(
                    text = summary.info.name,
                    style = MaterialTheme.typography.titleLarge
                )
                Spacer(Modifier.height(6.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TagChip(
                        text = "${summary.slotCount} " +
                            if (summary.slotCount == 1) "class" else "classes"
                    )
                    if (summary.info.ownerLabel.isNotBlank()) {
                        Spacer(Modifier.width(8.dp))
                        TagChip(text = summary.info.ownerLabel)
                    }
                }
                Spacer(Modifier.height(10.dp))
                Text(
                    text = if (summary.info.alarmsEnabled) {
                        "Alarms on — notifying before every class"
                    } else {
                        "Alarms off"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = if (summary.info.alarmsEnabled) accent
                    else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Column(
                modifier = Modifier.padding(end = 8.dp, top = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Box {
                    IconButton(onClick = { menuOpen = true }) {
                        Icon(Icons.Filled.MoreVert, contentDescription = "More actions")
                    }
                    DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                        MenuRow(Icons.Filled.Edit, "Edit classes") {
                            menuOpen = false; onEdit()
                        }
                        MenuRow(Icons.Filled.Schedule, "Period times") {
                            menuOpen = false; onPeriodTimes()
                        }
                        MenuRow(Icons.Filled.DriveFileRenameOutline, "Rename") {
                            menuOpen = false; onRename()
                        }
                        MenuRow(Icons.Filled.ContentCopy, "Duplicate") {
                            menuOpen = false; onDuplicate()
                        }
                        HorizontalDivider()
                        MenuRow(Icons.Filled.Share, "Share code") {
                            menuOpen = false; onShareCode()
                        }
                        MenuRow(Icons.Filled.Share, "Share .json file") {
                            menuOpen = false; onShareFile()
                        }
                        HorizontalDivider()
                        MenuRow(Icons.Filled.Delete, "Delete") {
                            menuOpen = false; onDelete()
                        }
                    }
                }
                Switch(
                    checked = summary.info.alarmsEnabled,
                    onCheckedChange = onToggleAlarms
                )
            }
        }
    }
}

@Composable
private fun MenuRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    onClick: () -> Unit
) {
    DropdownMenuItem(
        text = { Text(label) },
        leadingIcon = { Icon(icon, contentDescription = null, Modifier.size(20.dp)) },
        onClick = onClick
    )
}

/* ------------------------------------------------------------------ */

@Composable
private fun NameDialog(
    title: String,
    confirmLabel: String,
    initialName: String,
    initialOwner: String,
    askOwner: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (name: String, owner: String) -> Unit
) {
    var name by remember { mutableStateOf(initialName) }
    var owner by remember { mutableStateOf(initialOwner) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Name") },
                    placeholder = { Text("e.g. Semester 5") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                if (askOwner) {
                    Spacer(Modifier.height(12.dp))
                    OutlinedTextField(
                        value = owner,
                        onValueChange = { owner = it },
                        label = { Text("Whose timetable? (optional)") },
                        placeholder = { Text("e.g. Me, or a friend's name") },
                        singleLine = true,
                        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                            imeAction = ImeAction.Done
                        ),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = name.isNotBlank(),
                onClick = { onConfirm(name.trim(), owner.trim()) }
            ) { Text(confirmLabel) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}
