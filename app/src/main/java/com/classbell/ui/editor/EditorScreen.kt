package com.classbell.ui.editor

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryScrollableTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.classbell.alarm.AlarmScheduler
import com.classbell.data.TimetableRepository
import com.classbell.data.model.AlertKind
import com.classbell.data.model.ClassSlot
import com.classbell.data.model.ClassType
import com.classbell.data.model.DayOfWeek
import com.classbell.data.model.Periods
import com.classbell.data.model.TimetableInfo
import com.classbell.data.settings.AppSettings
import com.classbell.share.TimetableShare
import com.classbell.ui.TIME_FMT
import com.classbell.ui.components.TagChip
import com.classbell.ui.theme.subjectPalette
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EditorScreen(
    timetableId: Long,
    repository: TimetableRepository,
    onBack: () -> Unit,
    onOpenPeriodTimes: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    val infoFlow = remember(timetableId) { repository.observeTimetable(timetableId) }
    val slotsFlow = remember(timetableId) { repository.observeSlots(timetableId) }
    val info by infoFlow.collectAsStateWithLifecycle(initialValue = null)
    val slots by slotsFlow.collectAsStateWithLifecycle(initialValue = emptyList())

    val settings = remember(context) { AppSettings.get(context) }
    val settingsSnapshot by settings.state.collectAsStateWithLifecycle()

    var selectedDay by remember { mutableStateOf(DayOfWeek.MON) }
    var showWeekend by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<SlotDraft?>(null) }
    var menuOpen by remember { mutableStateOf(false) }
    var showLeadDialog by remember { mutableStateOf(false) }

    val timetable = info
    val days = remember(showWeekend) {
        if (showWeekend) DayOfWeek.WEEKDAYS + DayOfWeek.SAT else DayOfWeek.WEEKDAYS
    }
    // Hiding the Saturday tab while it is selected falls back to Monday, without
    // writing state during composition.
    val activeDay = if (selectedDay in days) selectedDay else DayOfWeek.MON

    fun rearmIfArmed() {
        if (timetable?.alarmsEnabled == true) AlarmScheduler.rescheduleInBackground(context)
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = timetable?.name ?: "Timetable",
                            style = MaterialTheme.typography.titleLarge,
                            maxLines = 1
                        )
                        Text(
                            text = "${slots.size} classes",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    Box {
                        IconButton(onClick = { menuOpen = true }) {
                            Icon(Icons.Filled.Schedule, contentDescription = "Timetable actions")
                        }
                        DropdownMenu(
                            expanded = menuOpen,
                            onDismissRequest = { menuOpen = false }
                        ) {
                            DropdownMenuItem(
                                text = { Text("Period times") },
                                leadingIcon = { Icon(Icons.Filled.Schedule, null) },
                                onClick = { menuOpen = false; onOpenPeriodTimes() }
                            )
                            DropdownMenuItem(
                                text = { Text("Share code") },
                                leadingIcon = { Icon(Icons.Filled.Share, null) },
                                onClick = {
                                    menuOpen = false
                                    scope.launch {
                                        repository.fullTimetable(timetableId)?.let {
                                            TimetableShare.shareCode(context, it)
                                        }
                                    }
                                }
                            )
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface
                )
            )
        }
    ) { innerPadding ->
        Column(Modifier.fillMaxSize().padding(innerPadding)) {

            if (timetable != null) {
                AlarmBanner(
                    info = timetable,
                    globalLeadMinutes = settingsSnapshot.defaultLeadMinutes,
                    onToggle = { enabled ->
                        scope.launch {
                            repository.setAlarmsEnabled(timetableId, enabled)
                            AlarmScheduler.rescheduleInBackground(context)
                        }
                    },
                    onEditLead = { showLeadDialog = true }
                )
            }

            PrimaryScrollableTabRow(
                selectedTabIndex = days.indexOf(activeDay).coerceAtLeast(0),
                edgePadding = 12.dp,
                containerColor = MaterialTheme.colorScheme.surface
            ) {
                days.forEach { day ->
                    val count = slots.count { it.day == day }
                    Tab(
                        selected = day == activeDay,
                        onClick = { selectedDay = day },
                        text = {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(day.shortLabel)
                                if (count > 0) {
                                    Spacer(Modifier.width(6.dp))
                                    Text(
                                        "$count",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                            }
                        }
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                FilterChip(
                    selected = showWeekend,
                    onClick = { showWeekend = !showWeekend },
                    label = { Text("Show Saturday") }
                )
                Spacer(Modifier.weight(1f))
                AssistChip(
                    onClick = {
                        editing = SlotDraft.newFor(timetableId, activeDay, slots)
                    },
                    label = { Text("Add class") },
                    leadingIcon = { Icon(Icons.Filled.Add, null, Modifier.size(18.dp)) }
                )
            }

            val daySlots = slots.filter { it.day == activeDay }.sortedBy { it.hour }

            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 32.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(Periods.HOURS, key = { it }) { hour ->
                    val slot = daySlots.firstOrNull { it.hour == hour }
                    val previous = daySlots.firstOrNull { it.hour == hour - 1 }
                    HourRow(
                        hour = hour,
                        slot = slot,
                        startLabel = timetable?.startOf(hour)?.format(TIME_FMT) ?: "--:--",
                        // Marked so it is obvious which rows are the *repeated*
                        // hour of a lab block and therefore will not notify.
                        isBlockContinuation = slot != null && previous != null &&
                            previous.course.trim().equals(slot.course.trim(), ignoreCase = true),
                        onClick = {
                            editing = slot?.let { SlotDraft.of(it) }
                                ?: SlotDraft.newAt(timetableId, activeDay, hour)
                        },
                        onCopyToNext = {
                            scope.launch {
                                val result = slot?.let { repository.copyToNextHour(it) }
                                if (result == TimetableRepository.CopyResult.COPIED) rearmIfArmed()
                                snackbarHostState.showSnackbar(
                                    when (result) {
                                        TimetableRepository.CopyResult.COPIED ->
                                            "Copied — H$hour–H${hour + 1} is now one block"

                                        TimetableRepository.CopyResult.HOUR_TAKEN ->
                                            "H${hour + 1} already has a class — delete it first"

                                        else -> "No hour after H$hour"
                                    }
                                )
                            }
                        },
                        onDelete = {
                            scope.launch {
                                slot?.let { repository.deleteSlotById(it.id) }
                                rearmIfArmed()
                                snackbarHostState.showSnackbar("Removed H$hour")
                            }
                        }
                    )
                }
            }
        }
    }

    if (showLeadDialog && timetable != null) {
        LeadTimeDialog(
            current = timetable.leadMinutesOverride,
            globalDefault = settingsSnapshot.defaultLeadMinutes,
            onDismiss = { showLeadDialog = false },
            onConfirm = { minutes ->
                showLeadDialog = false
                scope.launch {
                    repository.setLeadMinutesOverride(timetableId, minutes)
                    // Every alarm time for this timetable just moved.
                    AlarmScheduler.rescheduleInBackground(context)
                    snackbarHostState.showSnackbar(
                        if (minutes == null) {
                            "Following the global default " +
                                "(${settingsSnapshot.defaultLeadMinutes} min)"
                        } else {
                            "Alerts now fire $minutes min before class"
                        }
                    )
                }
            }
        )
    }

    editing?.let { draft ->
        SlotEditorDialog(
            draft = draft,
            takenHours = slots.filter { it.day == draft.day && it.id != draft.id }
                .map { it.hour }
                .toSet(),
            periodLabel = { hour -> timetable?.startOf(hour)?.format(TIME_FMT) ?: "--:--" },
            onDismiss = { editing = null },
            onDelete = if (draft.id == 0L) null else {
                {
                    val id = draft.id
                    editing = null
                    scope.launch {
                        repository.deleteSlotById(id)
                        rearmIfArmed()
                    }
                }
            },
            onSave = { saved ->
                editing = null
                scope.launch {
                    repository.upsertSlot(saved.toSlot())
                    rearmIfArmed()
                }
            },
            onSaveAndCopy = { saved ->
                editing = null
                scope.launch {
                    val slot = saved.toSlot()
                    repository.upsertSlot(slot)
                    val result = repository.copyToNextHour(slot)
                    rearmIfArmed()
                    snackbarHostState.showSnackbar(
                        when (result) {
                            TimetableRepository.CopyResult.COPIED ->
                                "Saved as one H${slot.hour}–H${slot.hour + 1} block"

                            TimetableRepository.CopyResult.HOUR_TAKEN ->
                                "Saved — H${slot.hour + 1} already has a class"

                            else -> "Saved (no hour after H${slot.hour})"
                        }
                    )
                }
            }
        )
    }
}

/* ------------------------------------------------------------------ */

@Composable
private fun AlarmBanner(
    info: TimetableInfo,
    globalLeadMinutes: Int,
    onToggle: (Boolean) -> Unit,
    onEditLead: () -> Unit
) {
    val effectiveLead = info.effectiveLeadMinutes(globalLeadMinutes)

    Card(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (info.alarmsEnabled) {
                MaterialTheme.colorScheme.primaryContainer
            } else {
                MaterialTheme.colorScheme.surfaceVariant
            }
        )
    ) {
        Column {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        text = if (info.alarmsEnabled) "Alarms on" else "Alarms off",
                        style = MaterialTheme.typography.titleSmall
                    )
                    Text(
                        text = if (info.alarmsEnabled) {
                            "Notifying $effectiveLead min before each block"
                        } else {
                            "Edits here will not fire any notifications"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(checked = info.alarmsEnabled, onCheckedChange = onToggle)
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 8.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    Icons.Filled.Timer,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "Lead time: $effectiveLead min" +
                        if (info.leadMinutesOverride == null) " (global default)" else " (this timetable)",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f)
                )
                TextButton(onClick = onEditLead) { Text("Change") }
            }
        }
    }
}

/** Per-timetable lead time, with an explicit "follow the global default" option. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LeadTimeDialog(
    current: Int?,
    globalDefault: Int,
    onDismiss: () -> Unit,
    onConfirm: (Int?) -> Unit
) {
    var override by remember { mutableStateOf(current) }
    var customText by remember {
        mutableStateOf(current?.takeIf { it !in Periods.LEAD_CHOICES }?.toString() ?: "")
    }
    val customParsed = customText.toIntOrNull()
    val customValid = customText.isEmpty() ||
        (customParsed != null && customParsed in Periods.MIN_LEAD_MINUTES..Periods.MAX_LEAD_MINUTES)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Lead time for this timetable") },
        text = {
            Column {
                Text(
                    "How many minutes before each class this timetable alerts you.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(12.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = override == null,
                        onClick = { override = null; customText = "" },
                        label = { Text("Default ($globalDefault min)") }
                    )
                    Periods.LEAD_CHOICES.forEach { minutes ->
                        FilterChip(
                            selected = override == minutes,
                            onClick = { override = minutes; customText = "" },
                            label = { Text("$minutes min") }
                        )
                    }
                }
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(
                    value = customText,
                    onValueChange = {
                        customText = it.filter(Char::isDigit).take(3)
                        customText.toIntOrNull()?.let { parsed -> override = parsed }
                    },
                    label = { Text("Or a custom number of minutes") },
                    singleLine = true,
                    isError = !customValid,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            TextButton(enabled = customValid, onClick = { onConfirm(override) }) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@Composable
private fun HourRow(
    hour: Int,
    slot: ClassSlot?,
    startLabel: String,
    isBlockContinuation: Boolean,
    onClick: () -> Unit,
    onCopyToNext: () -> Unit,
    onDelete: () -> Unit
) {
    val palette = slot?.let { subjectPalette(it.course) }

    Card(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(
            containerColor = palette?.container ?: MaterialTheme.colorScheme.surface
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = if (slot == null) 0.dp else 1.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (palette != null) {
                Box(Modifier.width(5.dp).fillMaxHeight().background(palette.accent))
            } else {
                Spacer(Modifier.width(5.dp))
            }

            Column(
                modifier = Modifier.width(64.dp).padding(vertical = 14.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = "H$hour",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    color = palette?.onContainer ?: MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = startLabel,
                    style = MaterialTheme.typography.labelSmall,
                    color = (palette?.onContainer ?: MaterialTheme.colorScheme.onSurfaceVariant)
                        .copy(alpha = 0.75f)
                )
            }

            Column(Modifier.weight(1f).padding(vertical = 12.dp)) {
                if (slot == null) {
                    Text(
                        text = "Free — tap to add",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    Text(
                        text = slot.course,
                        style = MaterialTheme.typography.titleSmall,
                        color = palette!!.onContainer
                    )
                    val detail = listOf(slot.batch, slot.room).filter { it.isNotBlank() }
                    if (detail.isNotEmpty()) {
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = detail.joinToString(" · "),
                            style = MaterialTheme.typography.bodySmall,
                            color = palette.onContainer.copy(alpha = 0.8f)
                        )
                    }
                    AnimatedVisibility(
                        visible = isBlockContinuation,
                        enter = fadeIn() + expandVertically(),
                        exit = fadeOut() + shrinkVertically()
                    ) {
                        Column {
                            Spacer(Modifier.height(6.dp))
                            TagChip(
                                text = "2nd hour of block · no alert",
                                container = palette.accent.copy(alpha = 0.18f),
                                content = palette.onContainer
                            )
                        }
                    }
                }
            }

            if (slot != null) {
                IconButton(onClick = onCopyToNext) {
                    Icon(
                        Icons.Filled.ContentCopy,
                        contentDescription = "Copy to next hour",
                        tint = palette!!.onContainer,
                        modifier = Modifier.size(20.dp)
                    )
                }
                IconButton(onClick = onDelete) {
                    Icon(
                        Icons.Filled.Delete,
                        contentDescription = "Delete",
                        tint = palette!!.onContainer,
                        modifier = Modifier.size(20.dp)
                    )
                }
            } else {
                IconButton(onClick = onClick) {
                    Icon(
                        Icons.Filled.Add,
                        contentDescription = "Add class",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }
    }
}

/* ------------------------------------------------------------------ */
/*  Add / edit dialog                                                 */
/* ------------------------------------------------------------------ */

data class SlotDraft(
    val id: Long,
    val timetableId: Long,
    val day: DayOfWeek,
    val hour: Int,
    val course: String,
    val batch: String,
    val room: String,
    val type: ClassType = ClassType.AUTO
) {
    fun toSlot() = ClassSlot(
        id = id,
        timetableId = timetableId,
        day = day,
        hour = hour,
        course = course.trim(),
        batch = batch.trim(),
        room = room.trim(),
        type = type
    )

    companion object {
        fun of(slot: ClassSlot) = SlotDraft(
            id = slot.id,
            timetableId = slot.timetableId,
            day = slot.day,
            hour = slot.hour,
            course = slot.course,
            batch = slot.batch,
            room = slot.room,
            type = slot.type
        )

        fun newAt(timetableId: Long, day: DayOfWeek, hour: Int) =
            SlotDraft(0L, timetableId, day, hour, "", "", "", ClassType.AUTO)

        /** Picks the first free hour on that day so "Add class" lands somewhere sensible. */
        fun newFor(timetableId: Long, day: DayOfWeek, existing: List<ClassSlot>): SlotDraft {
            val taken = existing.filter { it.day == day }.map { it.hour }.toSet()
            val hour = Periods.HOURS.firstOrNull { it !in taken } ?: Periods.HOURS.first()
            return newAt(timetableId, day, hour)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SlotEditorDialog(
    draft: SlotDraft,
    takenHours: Set<Int>,
    periodLabel: (Int) -> String,
    onDismiss: () -> Unit,
    onDelete: (() -> Unit)?,
    onSave: (SlotDraft) -> Unit,
    onSaveAndCopy: (SlotDraft) -> Unit
) {
    var hour by remember(draft) { mutableStateOf(draft.hour) }
    var course by remember(draft) { mutableStateOf(draft.course) }
    var batch by remember(draft) { mutableStateOf(draft.batch) }
    var room by remember(draft) { mutableStateOf(draft.room) }
    var type by remember(draft) { mutableStateOf(draft.type) }

    val edited = draft.copy(
        hour = hour, course = course, batch = batch, room = room, type = type
    )
    val canSave = course.isNotBlank()
    val nextHourFree = (hour + 1) in Periods.HOURS && (hour + 1) !in takenHours

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (draft.id == 0L) "Add class" else "Edit class") },
        text = {
            Column {
                Text(
                    text = "${draft.day.label} · hour",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(8.dp))

                // Hour picker: a wrapping row of chips beats a spinner here,
                // every option is one tap away.
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Periods.HOURS.forEach { candidate ->
                        FilterChip(
                            selected = candidate == hour,
                            onClick = { hour = candidate },
                            label = { Text("H$candidate") },
                            enabled = candidate == draft.hour || candidate !in takenHours
                        )
                    }
                }

                Spacer(Modifier.height(4.dp))
                Text(
                    text = "Starts ${periodLabel(hour)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Spacer(Modifier.height(14.dp))
                OutlinedTextField(
                    value = course,
                    onValueChange = { course = it },
                    label = { Text("Course") },
                    placeholder = { Text("e.g. 23CS2013 Database Management Systems") },
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = batch,
                    onValueChange = { batch = it },
                    label = { Text("Batch (optional)") },
                    placeholder = { Text("e.g. Batch 4 CTC II") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = room,
                    onValueChange = { room = it },
                    label = { Text("Room (optional)") },
                    placeholder = { Text("e.g. Lab 12") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                // Class type picks the alert sound/vibration profile.
                Spacer(Modifier.height(14.dp))
                Text(
                    text = "Alert profile",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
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
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "Detected as: ${AlertKind.resolve(type, course).label}" +
                        if (type == ClassType.AUTO) " (from the course name)" else "",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                if (nextHourFree) {
                    Spacer(Modifier.height(14.dp))
                    TextButton(
                        enabled = canSave,
                        onClick = { onSaveAndCopy(edited) }
                    ) {
                        Icon(Icons.Filled.ContentCopy, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Save and copy to H${hour + 1} (2-hour lab)")
                    }
                }
            }
        },
        confirmButton = {
            TextButton(enabled = canSave, onClick = { onSave(edited) }) { Text("Save") }
        },
        dismissButton = {
            Row {
                if (onDelete != null) {
                    TextButton(onClick = onDelete) {
                        Icon(Icons.Filled.Delete, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Delete")
                    }
                }
                TextButton(onClick = onDismiss) { Text("Cancel") }
            }
        }
    )
}
