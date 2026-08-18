package com.classbell.ui.editor

import android.app.TimePickerDialog
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.classbell.alarm.AlarmScheduler
import com.classbell.data.TimetableRepository
import com.classbell.data.model.Periods
import com.classbell.data.settings.AppSettings
import com.classbell.ui.TIME_FMT
import com.classbell.ui.components.TagChip
import kotlinx.coroutines.launch
import java.time.LocalTime

/**
 * Per-timetable period start times. Editing one here shifts that timetable's
 * classes and every alarm derived from them; other timetables are untouched.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PeriodTimesScreen(
    timetableId: Long,
    repository: TimetableRepository,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    val infoFlow = remember(timetableId) { repository.observeTimetable(timetableId) }
    val info by infoFlow.collectAsStateWithLifecycle(initialValue = null)

    val settings = remember(context) { AppSettings.get(context) }
    val settingsSnapshot by settings.state.collectAsStateWithLifecycle()

    val starts = info?.periodStarts ?: Periods.DEFAULT_STARTS
    val isCustomised = starts != Periods.DEFAULT_STARTS
    val effectiveLead = info?.effectiveLeadMinutes(settingsSnapshot.defaultLeadMinutes)
        ?: settingsSnapshot.defaultLeadMinutes

    fun save(hour: Int, time: LocalTime) {
        scope.launch {
            repository.updatePeriodStarts(timetableId, starts + (hour to time))
            if (info?.alarmsEnabled == true) AlarmScheduler.rescheduleInBackground(context)
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("Period times", style = MaterialTheme.typography.titleLarge)
                        Text(
                            text = info?.name.orEmpty(),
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
                    if (isCustomised) {
                        TextButton(onClick = {
                            scope.launch {
                                repository.resetPeriodStarts(timetableId)
                                if (info?.alarmsEnabled == true) {
                                    AlarmScheduler.rescheduleInBackground(context)
                                }
                                snackbarHostState.showSnackbar("Reset to the default times")
                            }
                        }) {
                            Icon(Icons.Filled.RestartAlt, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Reset")
                        }
                    }
                }
            )
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(innerPadding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.secondaryContainer
                    )
                ) {
                    Column(Modifier.padding(16.dp)) {
                        Text(
                            "These times belong to this timetable only.",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "Notifications fire $effectiveLead minutes before whatever you " +
                                "set here.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer
                                .copy(alpha = 0.85f)
                        )
                    }
                }
            }

            items(Periods.HOURS, key = { it }) { hour ->
                val time = starts[hour] ?: Periods.DEFAULT_STARTS.getValue(hour)
                val isDefault = time == Periods.DEFAULT_STARTS[hour]

                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            TimePickerDialog(
                                context,
                                { _, h, m -> save(hour, LocalTime.of(h, m)) },
                                time.hour,
                                time.minute,
                                true
                            ).show()
                        },
                    shape = RoundedCornerShape(16.dp),
                    elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "H$hour",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.width(48.dp)
                        )
                        Text(
                            text = time.format(TIME_FMT),
                            style = MaterialTheme.typography.headlineSmall
                        )
                        Spacer(Modifier.width(12.dp))
                        if (!isDefault) {
                            TagChip(
                                text = "changed",
                                container = MaterialTheme.colorScheme.tertiaryContainer,
                                content = MaterialTheme.colorScheme.onTertiaryContainer
                            )
                        }
                        Spacer(Modifier.weight(1f))
                        Icon(
                            Icons.Filled.Edit,
                            contentDescription = "Change H$hour",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }

            item { Spacer(Modifier.height(24.dp)) }
        }
    }
}
