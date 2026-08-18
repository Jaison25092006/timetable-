package com.classbell.ui.settings

import android.app.Activity
import android.content.Intent
import android.media.RingtoneManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Science
import androidx.compose.material.icons.filled.School
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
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
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.classbell.data.model.AlertKind
import com.classbell.data.settings.AlertImportance
import com.classbell.data.settings.AlertProfile
import com.classbell.data.settings.AppSettings
import com.classbell.data.settings.VibrationStyle
import com.classbell.data.settings.subjectKeyOf
import com.classbell.notify.Notifications
import com.classbell.ui.components.SectionHeader
import com.classbell.ui.components.TagChip
import com.classbell.ui.theme.subjectPalette
import kotlinx.coroutines.launch

/**
 * Sound + vibration per class kind, plus optional per-subject overrides.
 *
 * The screen makes the Android channel constraint visible rather than hiding it:
 * each profile is a separate notification channel, and editing one creates a fresh
 * channel (because the platform freezes sound/vibration at channel creation).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AlertProfilesScreen(
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    val settings = remember(context) { AppSettings.get(context) }
    val snapshot by settings.state.collectAsStateWithLifecycle()

    // Which profile the ringtone picker is currently editing.
    var pickingFor by remember { mutableStateOf<String?>(null) }
    var addSubjectOpen by remember { mutableStateOf(false) }

    val ringtonePicker = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val target = pickingFor
        pickingFor = null
        if (result.resultCode != Activity.RESULT_OK || target == null) return@rememberLauncherForActivityResult

        val uri: Uri? = result.data
            ?.getParcelableExtra(RingtoneManager.EXTRA_RINGTONE_PICKED_URI)
        // A null Uri from the picker means the user chose "Silent".
        val soundValue = uri?.toString() ?: AlertProfile.SILENT_SOUND
        applySound(settings, snapshot, target, soundValue)
        Notifications.syncChannels(context, settings.current())
        scope.launch { snackbarHostState.showSnackbar("Sound updated") }
    }

    fun launchPicker(profileKey: String, current: AlertProfile) {
        pickingFor = profileKey
        val existing = current.soundUri
            ?.takeIf { it != AlertProfile.SILENT_SOUND }
            ?.let { Uri.parse(it) }
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)

        ringtonePicker.launch(
            Intent(RingtoneManager.ACTION_RINGTONE_PICKER)
                .putExtra(RingtoneManager.EXTRA_RINGTONE_TYPE, RingtoneManager.TYPE_NOTIFICATION)
                .putExtra(RingtoneManager.EXTRA_RINGTONE_TITLE, "Alert sound")
                .putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_SILENT, true)
                .putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_DEFAULT, true)
                .putExtra(RingtoneManager.EXTRA_RINGTONE_EXISTING_URI, existing)
        )
    }

    fun update(profileKey: String, profile: AlertProfile) {
        when {
            profileKey == AlertKind.LECTURE.name -> settings.setLectureProfile(profile)
            profileKey == AlertKind.LAB.name -> settings.setLabProfile(profile)
            profileKey.startsWith("subject-") ->
                settings.setSubjectProfile(profileKey.removePrefix("subject-"), profile)
        }
        // New sound/vibration = new channel. Create it right away.
        Notifications.syncChannels(context, settings.current())
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = { Text("Sound & vibration") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                }
            )
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(innerPadding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                Card(
                    Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.secondaryContainer
                    )
                ) {
                    Column(Modifier.padding(16.dp)) {
                        Text(
                            "Labs can sound different from lectures",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "Android locks a notification channel's sound and vibration when the " +
                                "channel is made, so ClassBell keeps one channel per profile and " +
                                "swaps to a new one whenever you change these. That is why the " +
                                "system settings show \"Lecture alerts\" and \"Lab alerts\" " +
                                "separately.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer
                                .copy(alpha = 0.85f)
                        )
                    }
                }
            }

            item { SectionHeader("By class type") }

            item {
                ProfileCard(
                    icon = Icons.Filled.School,
                    title = "Lectures",
                    subtitle = "Any class not detected as a lab",
                    profileKey = AlertKind.LECTURE.name,
                    profile = snapshot.lectureProfile,
                    onChange = { update(AlertKind.LECTURE.name, it) },
                    onPickSound = { launchPicker(AlertKind.LECTURE.name, snapshot.lectureProfile) },
                    onTest = {
                        Notifications.sendTestNotification(
                            context, AlertKind.LECTURE.name, snapshot.lectureProfile
                        )
                        scope.launch { snackbarHostState.showSnackbar("Lecture test alert sent") }
                    }
                )
            }

            item {
                ProfileCard(
                    icon = Icons.Filled.Science,
                    title = "Labs",
                    subtitle = "Courses whose name contains \"Lab\", or set to Lab in the editor",
                    profileKey = AlertKind.LAB.name,
                    profile = snapshot.labProfile,
                    onChange = { update(AlertKind.LAB.name, it) },
                    onPickSound = { launchPicker(AlertKind.LAB.name, snapshot.labProfile) },
                    onTest = {
                        Notifications.sendTestNotification(
                            context, AlertKind.LAB.name, snapshot.labProfile
                        )
                        scope.launch { snackbarHostState.showSnackbar("Lab test alert sent") }
                    }
                )
            }

            item {
                SectionHeader("Per subject") {
                    TextButton(onClick = { addSubjectOpen = true }) { Text("Add") }
                }
            }

            if (snapshot.subjectProfiles.isEmpty()) {
                item {
                    Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(18.dp)) {
                        Text(
                            "No per-subject overrides. Add one to give a single course its own " +
                                "sound — handy for the class you keep missing.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(16.dp)
                        )
                    }
                }
            } else {
                snapshot.subjectProfiles.forEach { (subject, profile) ->
                    item(key = "subject-$subject") {
                        ProfileCard(
                            icon = Icons.Filled.MusicNote,
                            title = subject.uppercase(),
                            subtitle = "Overrides the lecture/lab profile for this course code",
                            profileKey = "subject-$subject",
                            profile = profile,
                            accentCourse = subject,
                            onChange = { update("subject-$subject", it) },
                            onPickSound = { launchPicker("subject-$subject", profile) },
                            onTest = {
                                Notifications.sendTestNotification(
                                    context, "subject-$subject", profile
                                )
                                scope.launch {
                                    snackbarHostState.showSnackbar("Test alert sent")
                                }
                            },
                            onRemove = {
                                settings.setSubjectProfile(subject, null)
                                Notifications.syncChannels(context, settings.current())
                                scope.launch {
                                    snackbarHostState.showSnackbar("Override removed")
                                }
                            }
                        )
                    }
                }
            }

            item { Spacer(Modifier.height(24.dp)) }
        }
    }

    if (addSubjectOpen) {
        AddSubjectDialog(
            onDismiss = { addSubjectOpen = false },
            onAdd = { course ->
                addSubjectOpen = false
                settings.setSubjectProfile(course, snapshot.lectureProfile)
                Notifications.syncChannels(context, settings.current())
            }
        )
    }
}

private fun applySound(
    settings: AppSettings,
    snapshot: com.classbell.data.settings.SettingsSnapshot,
    profileKey: String,
    soundValue: String
) {
    when {
        profileKey == AlertKind.LECTURE.name ->
            settings.setLectureProfile(snapshot.lectureProfile.copy(soundUri = soundValue))

        profileKey == AlertKind.LAB.name ->
            settings.setLabProfile(snapshot.labProfile.copy(soundUri = soundValue))

        profileKey.startsWith("subject-") -> {
            val subject = profileKey.removePrefix("subject-")
            val existing = snapshot.subjectProfiles[subject] ?: AlertProfile()
            settings.setSubjectProfile(subject, existing.copy(soundUri = soundValue))
        }
    }
}

/* ------------------------------------------------------------------ */

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ProfileCard(
    icon: ImageVector,
    title: String,
    subtitle: String,
    profileKey: String,
    profile: AlertProfile,
    onChange: (AlertProfile) -> Unit,
    onPickSound: () -> Unit,
    onTest: () -> Unit,
    accentCourse: String? = null,
    onRemove: (() -> Unit)? = null
) {
    val accent = accentCourse?.let { subjectPalette(it).accent }
        ?: MaterialTheme.colorScheme.primary

    Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp)) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(icon, contentDescription = null, tint = accent, modifier = Modifier.size(24.dp))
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
                if (onRemove != null) {
                    IconButton(onClick = onRemove) {
                        Icon(
                            Icons.Filled.Delete,
                            contentDescription = "Remove override",
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }

            Spacer(Modifier.height(14.dp))

            // Sound
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Sound", style = MaterialTheme.typography.labelLarge)
                    Text(
                        text = soundLabel(profile),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                TextButton(onClick = onPickSound) { Text("Change") }
            }

            Spacer(Modifier.height(10.dp))

            Text("Vibration", style = MaterialTheme.typography.labelLarge)
            Spacer(Modifier.height(6.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                VibrationStyle.entries.forEach { style ->
                    FilterChip(
                        selected = profile.vibration == style,
                        onClick = { onChange(profile.copy(vibration = style)) },
                        label = { Text(style.label) }
                    )
                }
            }

            Spacer(Modifier.height(12.dp))

            Text("Importance", style = MaterialTheme.typography.labelLarge)
            Spacer(Modifier.height(6.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AlertImportance.entries.forEach { importance ->
                    FilterChip(
                        selected = profile.importance == importance,
                        onClick = { onChange(profile.copy(importance = importance)) },
                        label = { Text(importance.label) }
                    )
                }
            }

            Spacer(Modifier.height(14.dp))

            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedButton(onClick = onTest) {
                    Icon(Icons.Filled.PlayArrow, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Test")
                }
                Spacer(Modifier.width(12.dp))
                TagChip(text = "channel …${profile.fingerprint()}")
            }
        }
    }
}

private fun soundLabel(profile: AlertProfile): String = when {
    profile.isSilent -> "Silent"
    profile.soundUri == null -> "System default notification sound"
    else -> profile.soundUri.substringAfterLast('/').ifBlank { "Custom sound" }
}

@Composable
private fun AddSubjectDialog(onDismiss: () -> Unit, onAdd: (String) -> Unit) {
    var text by remember { mutableStateOf("") }
    val key = subjectKeyOf(text)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Per-subject sound") },
        text = {
            Column {
                Text(
                    "Enter the course code (or paste the whole course name — only the code is " +
                        "used, so renaming the course later keeps the override).",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    label = { Text("Course code") },
                    placeholder = { Text("e.g. 23CS2013") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                if (key.isNotBlank()) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "Will match: $key",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }
        },
        confirmButton = {
            TextButton(enabled = key.isNotBlank(), onClick = { onAdd(text) }) { Text("Add") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}
