package com.classbell.ui.settings

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Animation
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.FileOpen
import androidx.compose.material.icons.filled.Group
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.NotificationsOff
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.classbell.alarm.AlarmScheduler
import com.classbell.data.TimetableRepository
import com.classbell.data.model.Periods
import com.classbell.data.settings.AppSettings
import com.classbell.notify.Notifications
import com.classbell.share.TimetableShare
import com.classbell.ui.components.InfoRow
import com.classbell.ui.components.SectionHeader
import com.classbell.ui.friendlyDate
import com.classbell.ui.theme.LocalGrantedColor
import com.classbell.util.PermissionUtils
import kotlinx.coroutines.launch

@Composable
fun SettingsScreen(
    repository: TimetableRepository,
    contentPadding: PaddingValues,
    /** Pre-filled when the user opened a shared .json or code from outside the app. */
    pendingImport: String?,
    onPendingImportConsumed: () -> Unit,
    onOpenImported: (Long) -> Unit,
    onOpenAlertProfiles: () -> Unit,
    onOpenShareContacts: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    val settings = remember(context) { AppSettings.get(context) }
    val snapshot by settings.state.collectAsStateWithLifecycle()

    val mutedDaysFlow = remember(repository) { repository.observeMutedDays() }
    val mutedDays by mutedDaysFlow.collectAsStateWithLifecycle(initialValue = emptySet())
    val mutedClassesFlow = remember(repository) { repository.observeMutedClasses() }
    val mutedClasses by mutedClassesFlow.collectAsStateWithLifecycle(initialValue = emptySet())

    var permissions by remember { mutableStateOf(PermissionUtils.status(context)) }
    var armedCount by remember { mutableIntStateOf(AlarmScheduler.armedAlarmCount(context)) }
    var importText by remember { mutableStateOf("") }
    var showImportDialog by remember { mutableStateOf(false) }
    var showCustomLeadDialog by remember { mutableStateOf(false) }

    // Anything a Settings deep-link changed shows up when we come back.
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                permissions = PermissionUtils.status(context)
                armedCount = AlarmScheduler.armedAlarmCount(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // A shared file or code arriving from outside opens the import sheet directly.
    LaunchedEffect(pendingImport) {
        if (pendingImport != null) {
            importText = pendingImport
            showImportDialog = true
            onPendingImportConsumed()
        }
    }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        permissions = PermissionUtils.status(context)
        if (granted) {
            AlarmScheduler.rescheduleInBackground(context)
        } else {
            PermissionUtils.safeStart(context, PermissionUtils.notificationSettingsIntent(context))
        }
    }

    val openFileLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        val text = TimetableShare.readFromUri(context, uri)
        if (text == null) {
            scope.launch { snackbarHostState.showSnackbar("Could not read that file") }
        } else {
            importText = text
            showImportDialog = true
        }
    }

    /** Lead-time edits change every alarm time, so re-arm right away. */
    fun setLead(minutes: Int) {
        settings.setDefaultLeadMinutes(minutes)
        AlarmScheduler.rescheduleInBackground(context) { count ->
            scope.launch {
                armedCount = count
                snackbarHostState.showSnackbar("Default lead time is now $minutes min")
            }
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        containerColor = MaterialTheme.colorScheme.background
    ) { _ ->
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = 16.dp,
                end = 16.dp,
                top = contentPadding.calculateTopPadding() + 12.dp,
                bottom = contentPadding.calculateBottomPadding() + 24.dp
            ),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            /* ---------------- alerts ---------------- */

            item { SectionHeader("Alerts") }

            item {
                LeadTimeCard(
                    current = snapshot.defaultLeadMinutes,
                    onPick = ::setLead,
                    onCustom = { showCustomLeadDialog = true }
                )
            }

            item {
                NavigationCard(
                    icon = Icons.Filled.VolumeUp,
                    title = "Sound & vibration",
                    subtitle = "Different alerts for lectures, labs and individual subjects",
                    onClick = onOpenAlertProfiles
                )
            }

            /* ---------------- sharing ---------------- */

            item { SectionHeader("Sharing") }

            item {
                NavigationCard(
                    icon = Icons.Filled.Group,
                    title = "Saved numbers",
                    subtitle = "Quick-pick chips for sharing a class to WhatsApp or SMS. " +
                        "Typed by hand — no contacts permission.",
                    onClick = onOpenShareContacts
                )
            }

            /* ---------------- mutes ---------------- */

            item { SectionHeader("Muted days") }

            item {
                MutedDatesCard(
                    mutedDays = mutedDays.sorted(),
                    cancelledClassCount = mutedClasses.size,
                    onUnmute = { date ->
                        scope.launch {
                            repository.setDayMuted(date, false)
                            AlarmScheduler.rescheduleInBackground(context)
                            snackbarHostState.showSnackbar("${friendlyDate(date)} un-muted")
                        }
                    }
                )
            }

            /* ---------------- permissions ---------------- */

            item { SectionHeader("Permissions") }

            item {
                Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp)) {
                    Column(Modifier.padding(16.dp)) {
                        Text(
                            text = if (permissions.allGood) {
                                "Everything ClassBell needs is granted"
                            } else {
                                "Some permissions are missing"
                            },
                            style = MaterialTheme.typography.titleMedium
                        )
                        Spacer(Modifier.height(4.dp))

                        PermissionRow(
                            label = "Notifications",
                            subtitle = "Required to show the alert at all",
                            granted = permissions.notificationsGranted,
                            onGrant = {
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                                    !Notifications.hasPostPermission(context)
                                ) {
                                    notificationPermissionLauncher
                                        .launch(Manifest.permission.POST_NOTIFICATIONS)
                                } else {
                                    PermissionUtils.safeStart(
                                        context,
                                        PermissionUtils.notificationSettingsIntent(context)
                                    )
                                }
                            }
                        )
                        PermissionRow(
                            label = "Exact alarms",
                            subtitle = "Fires on the exact minute, even in Doze",
                            granted = permissions.exactAlarmsGranted,
                            onGrant = {
                                PermissionUtils.safeStart(
                                    context,
                                    PermissionUtils.exactAlarmSettingsIntent(context)
                                )
                            }
                        )
                        PermissionRow(
                            label = "Ignore battery optimisation",
                            subtitle = "Stops the OS from killing the alarms",
                            granted = permissions.batteryOptimizationIgnored,
                            onGrant = {
                                PermissionUtils.safeStart(
                                    context,
                                    PermissionUtils.ignoreBatteryOptimizationsIntent(context),
                                    fallback = PermissionUtils.batteryOptimizationListIntent()
                                )
                            }
                        )
                    }
                }
            }

            item {
                OemNoteCard(onOpenAppSettings = {
                    PermissionUtils.safeStart(context, PermissionUtils.appSettingsIntent(context))
                })
            }

            /* ---------------- alarms ---------------- */

            item { SectionHeader("Scheduled alarms") }

            item {
                Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp)) {
                    Column(Modifier.padding(16.dp)) {
                        InfoRow("Armed for the next 7 days", "$armedCount alarms")
                        InfoRow("Default lead time", "${snapshot.defaultLeadMinutes} min")
                        InfoRow("Nightly refresh", "00:05")
                        InfoRow("Widget refresh", "every 5 min (inexact)")
                        Spacer(Modifier.height(12.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Button(
                                modifier = Modifier.weight(1f),
                                onClick = {
                                    // The callback lands on the scheduler's worker
                                    // thread, so hop back to Main before touching
                                    // Compose state.
                                    AlarmScheduler.rescheduleInBackground(context) { count ->
                                        scope.launch {
                                            armedCount = count
                                            snackbarHostState.showSnackbar(
                                                "Armed $count alarms for the next 7 days"
                                            )
                                        }
                                    }
                                }
                            ) {
                                Icon(Icons.Filled.Refresh, null, Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text("Reschedule")
                            }
                            OutlinedButton(
                                modifier = Modifier.weight(1f),
                                onClick = {
                                    if (PermissionUtils.notificationsEnabled(context)) {
                                        Notifications.sendTestNotification(context)
                                        scope.launch {
                                            snackbarHostState.showSnackbar("Test notification sent")
                                        }
                                    } else {
                                        scope.launch {
                                            snackbarHostState.showSnackbar(
                                                "Grant the notification permission first"
                                            )
                                        }
                                    }
                                }
                            ) {
                                Icon(Icons.Filled.Notifications, null, Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text("Test alert")
                            }
                        }
                    }
                }
            }

            /* ---------------- import ---------------- */

            item { SectionHeader("Import a timetable") }

            item {
                Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp)) {
                    Column(Modifier.padding(16.dp)) {
                        Text(
                            "Paste a ClassBell code a friend sent you, or open the .json file " +
                                "they shared. Imported timetables arrive with alarms off.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(12.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Button(
                                modifier = Modifier.weight(1f),
                                onClick = { importText = ""; showImportDialog = true }
                            ) { Text("Paste code") }
                            OutlinedButton(
                                modifier = Modifier.weight(1f),
                                onClick = {
                                    openFileLauncher.launch(
                                        arrayOf("application/json", "text/plain", "*/*")
                                    )
                                }
                            ) {
                                Icon(Icons.Filled.FileOpen, null, Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text("Open file")
                            }
                        }
                    }
                }
            }

            /* ---------------- appearance ---------------- */

            item { SectionHeader("Appearance") }

            item {
                Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            Icons.Filled.Animation,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(24.dp)
                        )
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                "Reduce motion",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                "Turns off card tilt, parallax, entrance animations and the " +
                                    "background blur. Nothing moves or disappears — it just " +
                                    "stops animating.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = snapshot.reduceMotion,
                            onCheckedChange = { settings.setReduceMotion(it) }
                        )
                    }
                }
            }

            item { SectionHeader("About") }

            item {
                Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp)) {
                    Column(Modifier.padding(16.dp)) {
                        Text(
                            "ClassBell works entirely on this phone. No account, no server, " +
                                "no internet permission — your timetables never leave the device " +
                                "unless you share them yourself.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }

    if (showImportDialog) {
        ImportDialog(
            initialText = importText,
            onDismiss = { showImportDialog = false },
            onImport = { text ->
                showImportDialog = false
                when (val result = TimetableShare.parse(text)) {
                    is TimetableShare.ImportResult.Failure -> scope.launch {
                        snackbarHostState.showSnackbar(result.message)
                    }

                    is TimetableShare.ImportResult.Success -> scope.launch {
                        val id = repository.insertFull(result.info, result.slots)
                        snackbarHostState.showSnackbar(
                            "Imported \"${result.info.name}\" — ${result.slots.size} classes, alarms off"
                        )
                        onOpenImported(id)
                    }
                }
            }
        )
    }

    if (showCustomLeadDialog) {
        CustomLeadDialog(
            current = snapshot.defaultLeadMinutes,
            onDismiss = { showCustomLeadDialog = false },
            onConfirm = { minutes ->
                showCustomLeadDialog = false
                setLead(minutes)
            }
        )
    }
}

/* ------------------------------------------------------------------ */
/*  Lead time                                                         */
/* ------------------------------------------------------------------ */

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LeadTimeCard(
    current: Int,
    onPick: (Int) -> Unit,
    onCustom: () -> Unit
) {
    Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp)) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    Icons.Filled.Timer,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(24.dp)
                )
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        "Default lead time",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        "How long before a class the alert fires. Any timetable can override this.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            Spacer(Modifier.height(12.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Periods.LEAD_CHOICES.forEach { minutes ->
                    FilterChip(
                        selected = current == minutes,
                        onClick = { onPick(minutes) },
                        label = { Text("$minutes min") }
                    )
                }
                FilterChip(
                    selected = current !in Periods.LEAD_CHOICES,
                    onClick = onCustom,
                    label = {
                        Text(
                            if (current !in Periods.LEAD_CHOICES) "$current min" else "Custom…"
                        )
                    }
                )
            }
        }
    }
}

@Composable
private fun CustomLeadDialog(
    current: Int,
    onDismiss: () -> Unit,
    onConfirm: (Int) -> Unit
) {
    var text by remember { mutableStateOf(current.toString()) }
    val parsed = text.toIntOrNull()
    val valid = parsed != null && parsed in Periods.MIN_LEAD_MINUTES..Periods.MAX_LEAD_MINUTES

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Custom lead time") },
        text = {
            Column {
                Text(
                    "Minutes before the class starts " +
                        "(${Periods.MIN_LEAD_MINUTES}–${Periods.MAX_LEAD_MINUTES}).",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it.filter(Char::isDigit).take(3) },
                    label = { Text("Minutes") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    isError = text.isNotEmpty() && !valid,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            TextButton(enabled = valid, onClick = { onConfirm(parsed!!) }) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

/* ------------------------------------------------------------------ */
/*  Muted dates                                                       */
/* ------------------------------------------------------------------ */

@Composable
private fun MutedDatesCard(
    mutedDays: List<java.time.LocalDate>,
    cancelledClassCount: Int,
    onUnmute: (java.time.LocalDate) -> Unit
) {
    Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp)) {
        Column(Modifier.padding(16.dp)) {
            if (mutedDays.isEmpty() && cancelledClassCount == 0) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        Icons.Filled.NotificationsOff,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(22.dp)
                    )
                    Spacer(Modifier.width(12.dp))
                    Text(
                        "Nothing is muted. Use \"Mute today\" on the Home tab for a holiday, " +
                            "or the bell icon on a single class to cancel just that one.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                return@Column
            }

            if (mutedDays.isNotEmpty()) {
                Text(
                    "Whole days muted",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold
                )
                Spacer(Modifier.height(4.dp))
                mutedDays.forEachIndexed { index, date ->
                    if (index > 0) {
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = friendlyDate(date) +
                                if (date == java.time.LocalDate.now()) " · today" else "",
                            style = MaterialTheme.typography.bodyLarge,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(onClick = { onUnmute(date) }) { Text("Un-mute") }
                    }
                }
            }

            if (cancelledClassCount > 0) {
                if (mutedDays.isNotEmpty()) Spacer(Modifier.height(8.dp))
                Text(
                    "$cancelledClassCount individual " +
                        (if (cancelledClassCount == 1) "class" else "classes") +
                        " cancelled — restore them from the Today list on Home.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

/* ------------------------------------------------------------------ */
/*  Shared bits                                                       */
/* ------------------------------------------------------------------ */

@Composable
private fun NavigationCard(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick),
        shape = RoundedCornerShape(20.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(24.dp)
            )
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Icon(
                Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun PermissionRow(
    label: String,
    subtitle: String,
    granted: Boolean,
    onGrant: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = if (granted) Icons.Filled.CheckCircle else Icons.Filled.Warning,
            contentDescription = null,
            tint = if (granted) LocalGrantedColor.current else MaterialTheme.colorScheme.error,
            modifier = Modifier.size(22.dp)
        )
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.bodyLarge)
            Text(
                subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        if (granted) {
            Text(
                "Granted",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        } else {
            TextButton(onClick = onGrant) { Text("Grant") }
        }
    }
}

@Composable
private fun OemNoteCard(onOpenAppSettings: () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.tertiaryContainer
        )
    ) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.Top) {
            Icon(
                Icons.Filled.Info,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onTertiaryContainer,
                modifier = Modifier.size(22.dp)
            )
            Spacer(Modifier.width(12.dp))
            Column {
                Text(
                    "One extra step on Xiaomi / Realme / Oppo / Vivo",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onTertiaryContainer
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    "These phones kill background apps even with battery optimisation off. " +
                        "Open Settings → Apps → ClassBell and turn on \"Autostart\" " +
                        "(MIUI/ColorOS/Funtouch), then set battery usage to \"No restrictions\". " +
                        "Also lock ClassBell in the recent-apps switcher.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onTertiaryContainer
                )
                Spacer(Modifier.height(8.dp))
                TextButton(onClick = onOpenAppSettings) { Text("Open app settings") }
            }
        }
    }
}

@Composable
private fun ImportDialog(
    initialText: String,
    onDismiss: () -> Unit,
    onImport: (String) -> Unit
) {
    var text by remember { mutableStateOf(initialText) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Import timetable") },
        text = {
            Column {
                Text(
                    "Paste the code (it starts with CBELL1:) or the whole JSON.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    label = { Text("Code") },
                    minLines = 4,
                    maxLines = 8,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            TextButton(enabled = text.isNotBlank(), onClick = { onImport(text) }) {
                Text("Import")
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}
