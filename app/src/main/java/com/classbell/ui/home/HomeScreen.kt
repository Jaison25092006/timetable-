package com.classbell.ui.home

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Coffee
import androidx.compose.material.icons.filled.EventAvailable
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.NotificationsOff
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.School
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.classbell.alarm.AlarmScheduler
import com.classbell.data.ActiveSchedule
import com.classbell.data.TimetableRepository
import com.classbell.data.observeActiveSchedule
import com.classbell.data.settings.AppSettings
import com.classbell.ui.FreeGap
import com.classbell.ui.Occurrence
import com.classbell.ui.TIME_FMT
import com.classbell.ui.components.EmptyState
import com.classbell.ui.components.Pulsing
import com.classbell.ui.components.SectionHeader
import com.classbell.ui.components.SubjectDot
import com.classbell.ui.components.TagChip
import com.classbell.ui.countdownLabel
import com.classbell.ui.durationLabel
import com.classbell.ui.freeGaps
import com.classbell.ui.friendlyDate
import com.classbell.ui.liveAt
import com.classbell.ui.nextAfter
import com.classbell.ui.nextOccurrence
import com.classbell.ui.occurrencesOn
import com.classbell.ui.rememberNowValue
import com.classbell.ui.remainingAfter
import com.classbell.share.MessageLaunchers
import com.classbell.ui.share.ShareClassSheet
import com.classbell.ui.share.ShareRequest
import com.classbell.ui.share.toDayShareRequest
import com.classbell.ui.share.toShareRequest
import com.classbell.ui.theme.DepthBackground
import com.classbell.ui.theme.DepthLevel
import com.classbell.ui.theme.depthShadow
import com.classbell.ui.theme.entranceAnimation
import com.classbell.ui.theme.glassSurface
import com.classbell.ui.theme.tiltOnDrag
import com.classbell.ui.theme.subjectPalette
import kotlinx.coroutines.launch
import java.time.Duration
import java.time.LocalDateTime

@Composable
fun HomeScreen(
    repository: TimetableRepository,
    contentPadding: PaddingValues,
    onGoToTimetables: () -> Unit,
    onManageShareContacts: () -> Unit
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    val settings = remember(context) { AppSettings.get(context) }

    val scheduleFlow = remember(repository, settings) {
        repository.observeActiveSchedule(settings)
    }
    val schedule by scheduleFlow.collectAsStateWithLifecycle(initialValue = ActiveSchedule())

    // 1s tick: the hero countdown runs live.
    val now = rememberNowValue(1_000L)
    val today = now.toLocalDate()

    val todays = schedule.timetables.occurrencesOn(
        today,
        schedule.defaultLeadMinutes,
        schedule.mutes
    )
    val gaps = remember(todays) { todays.freeGaps() }
    val dayMuted = schedule.mutes.isDayMuted(today)

    val live = todays.liveAt(now)
    val nextToday = todays.nextAfter(now)
    val next = nextToday ?: schedule.timetables.nextOccurrence(
        now, schedule.defaultLeadMinutes, schedule.mutes
    )
    val remaining = todays.remainingAfter(now)
    val liveGap = gaps.firstOrNull { it.isLiveAt(now) }
    val nextGap = gaps.firstOrNull { it.start.isAfter(now) }

    /** Any mute change alters what is armed, so re-arm immediately. */
    fun rearm() = AlarmScheduler.rescheduleInBackground(context)

    // Non-null while the share bottom sheet is open.
    var shareRequest by remember { mutableStateOf<ShareRequest?>(null) }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        containerColor = MaterialTheme.colorScheme.background
    ) { _ ->
        if (schedule.isEmpty) {
            Box(
                modifier = Modifier.fillMaxSize().padding(contentPadding),
                contentAlignment = Alignment.Center
            ) {
                EmptyState(
                    icon = Icons.Filled.NotificationsActive,
                    title = "No alarms armed",
                    message = "Turn on the alarm switch for a timetable and ClassBell will alert " +
                        "you before every class.",
                    action = { Button(onClick = onGoToTimetables) { Text("Open timetables") } }
                )
            }
            return@Scaffold
        }

        // Background drifts slower than the list, which is what sells the idea
        // that the cards are floating above it rather than painted on it.
        val listState = rememberLazyListState()
        val scrollPx by remember {
            derivedStateOf {
                (listState.firstVisibleItemIndex * 320 +
                    listState.firstVisibleItemScrollOffset).toFloat()
            }
        }

        DepthBackground(
            modifier = Modifier.fillMaxSize(),
            accent = live?.course?.let { subjectAccent(it) } ?: next?.course?.let { subjectAccent(it) },
            parallax = -scrollPx * 0.10f
        ) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            state = listState,
            contentPadding = PaddingValues(
                start = 16.dp,
                end = 16.dp,
                top = contentPadding.calculateTopPadding() + 8.dp,
                bottom = contentPadding.calculateBottomPadding() + 24.dp
            ),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                Text(
                    text = friendlyDate(today),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 4.dp, top = 4.dp)
                )
            }

            // Muted-today banner, impossible to miss and one tap to undo.
            item {
                AnimatedVisibility(
                    visible = dayMuted,
                    enter = fadeIn(),
                    exit = fadeOut()
                ) {
                    MutedTodayBanner(
                        onUnmute = {
                            scope.launch {
                                repository.setDayMuted(today, false)
                                rearm()
                                snackbarHostState.showSnackbar("Today un-muted — alarms are back")
                            }
                        }
                    )
                }
            }

            item {
                HeroCard(
                    live = live,
                    next = next,
                    now = now,
                    dayMuted = dayMuted,
                    showTimetableName = schedule.timetables.size > 1,
                    onShare = { occurrence -> shareRequest = occurrence.toShareRequest() }
                )
            }

            // Free-period indicator.
            if (!dayMuted) {
                item {
                    FreePeriodCard(liveGap = liveGap, nextGap = nextGap, now = now)
                }
            }

            item {
                MuteTodayRow(
                    muted = dayMuted,
                    onToggle = { muted ->
                        scope.launch {
                            repository.setDayMuted(today, muted)
                            rearm()
                            snackbarHostState.showSnackbar(
                                if (muted) "Today muted — no alarms will fire"
                                else "Today un-muted"
                            )
                        }
                    }
                )
            }

            item {
                SectionHeader(
                    text = if (remaining.isEmpty()) "Today" else "Rest of today",
                    trailing = {
                        if (remaining.isNotEmpty()) {
                            Text(
                                "${remaining.count { !it.muted }} left",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        if (todays.isNotEmpty()) {
                            TextButton(
                                onClick = { shareRequest = todays.toDayShareRequest(today) }
                            ) {
                                Icon(Icons.Filled.Share, null, Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Share day")
                            }
                        }
                    }
                )
            }

            if (remaining.isEmpty()) {
                item { DoneForTodayCard(hasClassesToday = todays.isNotEmpty()) }
            } else {
                // Interleave classes with the free gaps between them so the
                // timeline reads as a continuous day.
                val timeline = buildTimeline(remaining, gaps, now)
                itemsIndexed(timeline, key = { _, item -> item.key }) { index, item ->
                    when (item) {
                        is TimelineItem.ClassItem -> TimelineRow(
                            occurrence = item.occurrence,
                            now = now,
                            index = index,
                            isFirst = index == 0,
                            isLast = index == timeline.lastIndex,
                            showTimetableName = schedule.timetables.size > 1,
                            dayMuted = dayMuted,
                            onToggleMute = { muted ->
                                val occurrence = item.occurrence
                                scope.launch {
                                    repository.setClassMuted(
                                        date = occurrence.date,
                                        timetableId = occurrence.timetableId,
                                        day = occurrence.day,
                                        hour = occurrence.startHour,
                                        muted = muted
                                    )
                                    rearm()
                                    snackbarHostState.showSnackbar(
                                        if (muted) {
                                            "${occurrence.course} cancelled for today"
                                        } else {
                                            "${occurrence.course} is back on"
                                        }
                                    )
                                }
                            },
                            onShare = { shareRequest = item.occurrence.toShareRequest() }
                        )

                        is TimelineItem.FreeItem -> FreeTimelineRow(
                            gap = item.gap,
                            now = now,
                            isLast = index == timeline.lastIndex
                        )
                    }
                }
            }
        }
        }
    }

    shareRequest?.let { request ->
        ShareClassSheet(
            request = request,
            onDismiss = { shareRequest = null },
            onManageContacts = {
                shareRequest = null
                onManageShareContacts()
            },
            onResult = { result ->
                if (result == MessageLaunchers.Result.FELL_BACK_TO_CHOOSER) {
                    scope.launch {
                        snackbarHostState.showSnackbar(
                            "That app isn't installed — opened the share sheet instead"
                        )
                    }
                } else if (result == MessageLaunchers.Result.FAILED) {
                    scope.launch {
                        snackbarHostState.showSnackbar("Nothing on this phone can share text")
                    }
                }
            }
        )
    }
}

/* ------------------------------------------------------------------ */
/*  Timeline model                                                    */
/* ------------------------------------------------------------------ */

private sealed interface TimelineItem {
    val start: LocalDateTime
    val key: String

    data class ClassItem(val occurrence: Occurrence) : TimelineItem {
        override val start: LocalDateTime get() = occurrence.start
        override val key: String get() = "c-${occurrence.key}"
    }

    data class FreeItem(val gap: FreeGap) : TimelineItem {
        override val start: LocalDateTime get() = gap.start
        override val key: String get() = "f-${gap.date.toEpochDay()}-${gap.startHour}"
    }
}

private fun buildTimeline(
    remaining: List<Occurrence>,
    gaps: List<FreeGap>,
    now: LocalDateTime
): List<TimelineItem> {
    val items = mutableListOf<TimelineItem>()
    remaining.forEach { items += TimelineItem.ClassItem(it) }
    gaps.filter { it.end.isAfter(now) }.forEach { items += TimelineItem.FreeItem(it) }
    return items.sortedBy { it.start }
}

/* ------------------------------------------------------------------ */
/*  Hero: now & next                                                  */
/* ------------------------------------------------------------------ */

@Composable
private fun HeroCard(
    live: Occurrence?,
    next: Occurrence?,
    now: LocalDateTime,
    dayMuted: Boolean,
    showTimetableName: Boolean,
    onShare: (Occurrence) -> Unit
) {
    val focus = live ?: next
    if (focus == null) {
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(28.dp),
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surfaceVariant
            )
        ) {
            Column(Modifier.padding(24.dp)) {
                Text("Nothing coming up", style = MaterialTheme.typography.headlineSmall)
                Spacer(Modifier.height(6.dp))
                Text(
                    "No classes in the next 7 days on your armed timetables.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        return
    }

    val palette = subjectPalette(focus.course)
    val isLive = live != null
    val target = if (isLive) focus.end else focus.start

    // The highest surface on the screen: deepest shadow, subject-tinted glass,
    // and the only card that tilts under the finger.
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .entranceAnimation(index = 0)
            .tiltOnDrag(maxDegrees = 8f)
            .depthShadow(DepthLevel.HERO, RoundedCornerShape(28.dp), accent = palette.accent)
            .glassSurface(
                shape = RoundedCornerShape(28.dp),
                tint = palette.container,
                // Nearly opaque: this card carries the largest type on the screen
                // and has to stay readable outdoors.
                opacity = 0.94f,
                accent = palette.accent
            )
    ) {
        Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
            // Subject-coloured rail down the left edge.
            Box(
                Modifier
                    .width(8.dp)
                    .fillMaxHeight()
                    .background(palette.accent)
            )
            Column(Modifier.padding(20.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    SubjectDot(palette.accent, size = 10)
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = if (isLive) "HAPPENING NOW" else "UP NEXT",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = palette.accent,
                        letterSpacing = 1.2.sp
                    )
                    Spacer(Modifier.weight(1f))
                    if (showTimetableName) {
                        TagChip(
                            text = focus.timetableName,
                            container = palette.accent.copy(alpha = 0.16f),
                            content = palette.onContainer
                        )
                    }
                    IconButton(
                        onClick = { onShare(focus) },
                        modifier = Modifier.size(32.dp)
                    ) {
                        Icon(
                            Icons.Filled.Share,
                            contentDescription = "Share ${focus.course}",
                            tint = palette.onContainer.copy(alpha = 0.8f),
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }

                Spacer(Modifier.height(12.dp))

                Text(
                    text = focus.course,
                    style = MaterialTheme.typography.headlineSmall,
                    color = palette.onContainer
                )

                Spacer(Modifier.height(10.dp))

                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = "${focus.start.format(TIME_FMT)} – ${focus.end.format(TIME_FMT)}",
                        style = MaterialTheme.typography.titleMedium,
                        color = palette.onContainer
                    )
                    Spacer(Modifier.width(10.dp))
                    TagChip(
                        text = if (focus.block.isMultiHour) {
                            "H${focus.block.startHour}–H${focus.block.endHour}"
                        } else {
                            "H${focus.block.startHour}"
                        },
                        container = palette.accent.copy(alpha = 0.16f),
                        content = palette.onContainer
                    )
                }

                val detail = listOf(focus.batch, focus.room).filter { it.isNotBlank() }
                if (detail.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            Icons.Filled.Place,
                            contentDescription = null,
                            tint = palette.onContainer.copy(alpha = 0.75f),
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = detail.joinToString(" · "),
                            style = MaterialTheme.typography.bodyMedium,
                            color = palette.onContainer.copy(alpha = 0.85f)
                        )
                    }
                }

                Spacer(Modifier.height(16.dp))

                // The live bit: crossfades whenever the digits change.
                Row(verticalAlignment = Alignment.Bottom) {
                    Text(
                        text = if (isLive) "ends in " else "starts in ",
                        style = MaterialTheme.typography.bodyMedium,
                        color = palette.onContainer.copy(alpha = 0.8f),
                        modifier = Modifier.padding(bottom = 6.dp)
                    )
                    Pulsing(enabled = !isLive && isImminent(now, focus.start)) {
                        AnimatedContent(
                            targetState = countdownLabel(now, target),
                            transitionSpec = {
                                fadeIn(tween(180)) togetherWith fadeOut(tween(180))
                            },
                            label = "countdown"
                        ) { label ->
                            Text(
                                text = label,
                                style = MaterialTheme.typography.displaySmall,
                                color = palette.onContainer
                            )
                        }
                    }
                }

                if (!isLive) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = if (dayMuted && focus.date == now.toLocalDate()) {
                            "Today is muted — no alert for this one"
                        } else {
                            "Alert at ${focus.notifyAt.format(TIME_FMT)}" +
                                " (${focus.leadMinutes} min before)" +
                                if (focus.date != now.toLocalDate()) {
                                    " · ${friendlyDate(focus.date)}"
                                } else {
                                    ""
                                }
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.onContainer.copy(alpha = 0.7f)
                    )
                }
            }
        }
    }
}

/** Subject accent for the backdrop blob, resolved against the current scheme. */
@Composable
private fun subjectAccent(course: String) = subjectPalette(course).accent

/** Pulse only inside the last 10 minutes, so it means something. */
private fun isImminent(now: LocalDateTime, start: LocalDateTime): Boolean =
    Duration.between(now, start).toMinutes() in 0..10

/* ------------------------------------------------------------------ */
/*  Free-period card                                                  */
/* ------------------------------------------------------------------ */

@Composable
private fun FreePeriodCard(liveGap: FreeGap?, nextGap: FreeGap?, now: LocalDateTime) {
    if (liveGap == null && nextGap == null) return

    val inGap = liveGap != null
    val gap = liveGap ?: nextGap!!

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.tertiaryContainer
        )
    ) {
        Row(Modifier.padding(18.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(
                Icons.Filled.Coffee,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onTertiaryContainer,
                modifier = Modifier.size(26.dp)
            )
            Spacer(Modifier.width(14.dp))
            Column {
                if (inGap) {
                    val nextName = gap.nextOccurrence?.course
                    Text(
                        text = if (nextName != null) {
                            "You're free until $nextName at ${gap.end.format(TIME_FMT)}"
                        } else {
                            "You're free until ${gap.end.format(TIME_FMT)}"
                        },
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onTertiaryContainer
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = "${countdownLabel(now, gap.end)} of free time left" +
                            " · H${gap.startHour}" +
                            if (gap.hourCount > 1) "–H${gap.endHour}" else "",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onTertiaryContainer.copy(alpha = 0.85f)
                    )
                } else {
                    Text(
                        text = "Next free period at ${gap.start.format(TIME_FMT)}",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onTertiaryContainer
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = "In ${countdownLabel(now, gap.start)}" +
                            " · ${durationLabel(gap.durationMinutes)} free",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onTertiaryContainer.copy(alpha = 0.85f)
                    )
                }
            }
        }
    }
}

/* ------------------------------------------------------------------ */
/*  Mute controls                                                     */
/* ------------------------------------------------------------------ */

@Composable
private fun MutedTodayBanner(onUnmute: () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.errorContainer
        )
    ) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(
                Icons.Filled.NotificationsOff,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onErrorContainer,
                modifier = Modifier.size(24.dp)
            )
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    "Today is muted",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onErrorContainer
                )
                Text(
                    "No class alarms will fire today. Your timetable is untouched.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onErrorContainer.copy(alpha = 0.85f)
                )
            }
            TextButton(onClick = onUnmute) { Text("Un-mute") }
        }
    }
}

@Composable
private fun MuteTodayRow(muted: Boolean, onToggle: (Boolean) -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = if (muted) Icons.Filled.NotificationsOff
                else Icons.Filled.NotificationsActive,
                contentDescription = null,
                tint = if (muted) MaterialTheme.colorScheme.error
                else MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(22.dp)
            )
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text("Mute today", style = MaterialTheme.typography.bodyLarge)
                Text(
                    "Holiday or a day off — silence every alarm without deleting anything",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Switch(checked = muted, onCheckedChange = onToggle)
        }
    }
}

/* ------------------------------------------------------------------ */
/*  Today timeline                                                    */
/* ------------------------------------------------------------------ */

@Composable
private fun TimelineRow(
    occurrence: Occurrence,
    now: LocalDateTime,
    index: Int,
    isFirst: Boolean,
    isLast: Boolean,
    showTimetableName: Boolean,
    dayMuted: Boolean,
    onToggleMute: (Boolean) -> Unit,
    onShare: () -> Unit
) {
    val palette = subjectPalette(occurrence.course)
    val isLive = occurrence.isLiveAt(now) && !occurrence.muted
    // A whole-day mute is controlled by the banner, not by each row.
    val singlyMuted = occurrence.muted && !dayMuted

    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
        // Time rail
        Column(
            modifier = Modifier.width(52.dp).padding(top = 12.dp),
            horizontalAlignment = Alignment.End
        ) {
            Text(
                text = occurrence.start.format(TIME_FMT),
                style = MaterialTheme.typography.titleSmall,
                color = if (isLive) palette.accent else MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = occurrence.end.format(TIME_FMT),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        // Rail with the dot
        Column(
            modifier = Modifier.width(28.dp).fillMaxHeight(),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(
                Modifier
                    .width(2.dp)
                    .height(14.dp)
                    .background(
                        if (isFirst) Color.Transparent
                        else MaterialTheme.colorScheme.outlineVariant
                    )
            )
            Box(
                Modifier
                    .size(if (isLive) 14.dp else 10.dp)
                    .clip(CircleShape)
                    .background(
                        if (occurrence.muted) MaterialTheme.colorScheme.outline
                        else palette.accent
                    )
            )
            if (!isLast) {
                Box(
                    Modifier
                        .width(2.dp)
                        .height(70.dp)
                        .background(MaterialTheme.colorScheme.outlineVariant)
                )
            }
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 4.dp)
                .entranceAnimation(index = index)
                .depthShadow(
                    level = if (isLive) DepthLevel.RAISED else DepthLevel.RESTING,
                    shape = RoundedCornerShape(18.dp),
                    accent = if (occurrence.muted) null else palette.accent
                )
                .glassSurface(
                    shape = RoundedCornerShape(18.dp),
                    tint = if (occurrence.muted) {
                        MaterialTheme.colorScheme.surfaceVariant
                    } else {
                        palette.container
                    },
                    opacity = 0.92f,
                    accent = if (occurrence.muted) null else palette.accent
                )
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(start = 14.dp, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f).padding(vertical = 14.dp)) {
                    Text(
                        text = occurrence.course,
                        style = MaterialTheme.typography.titleMedium,
                        color = if (occurrence.muted) {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        } else {
                            palette.onContainer
                        },
                        textDecoration = if (occurrence.muted) TextDecoration.LineThrough else null
                    )
                    val detail = buildList {
                        if (occurrence.batch.isNotBlank()) add(occurrence.batch)
                        if (occurrence.room.isNotBlank()) add(occurrence.room)
                        if (showTimetableName) add(occurrence.timetableName)
                    }
                    if (detail.isNotEmpty()) {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = detail.joinToString(" · "),
                            style = MaterialTheme.typography.bodySmall,
                            color = if (occurrence.muted) {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            } else {
                                palette.onContainer.copy(alpha = 0.8f)
                            }
                        )
                    }
                    if (singlyMuted) {
                        Spacer(Modifier.height(6.dp))
                        TagChip(
                            text = "Cancelled today",
                            container = MaterialTheme.colorScheme.errorContainer,
                            content = MaterialTheme.colorScheme.onErrorContainer
                        )
                    }
                }

                IconButton(onClick = onShare) {
                    Icon(
                        Icons.Filled.Share,
                        contentDescription = "Share ${occurrence.course}",
                        tint = if (occurrence.muted) {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        } else {
                            palette.onContainer.copy(alpha = 0.7f)
                        },
                        modifier = Modifier.size(20.dp)
                    )
                }

                // Per-class cancel. Disabled while the whole day is muted, since
                // the day-level mute already covers it.
                IconButton(
                    onClick = { onToggleMute(!occurrence.muted) },
                    enabled = !dayMuted
                ) {
                    Icon(
                        imageVector = if (occurrence.muted) Icons.Filled.NotificationsActive
                        else Icons.Filled.NotificationsOff,
                        contentDescription = if (occurrence.muted) {
                            "Restore this class"
                        } else {
                            "Cancel this class today"
                        },
                        tint = if (occurrence.muted) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            palette.onContainer.copy(alpha = 0.7f)
                        },
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }
    }
}

/** A free gap rendered inline in the timeline — dashed, quieter, unmistakably not a class. */
@Composable
private fun FreeTimelineRow(gap: FreeGap, now: LocalDateTime, isLast: Boolean) {
    val isNow = gap.isLiveAt(now)

    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
        Column(
            modifier = Modifier.width(52.dp).padding(top = 12.dp),
            horizontalAlignment = Alignment.End
        ) {
            Text(
                text = gap.start.format(TIME_FMT),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        Column(
            modifier = Modifier.width(28.dp).fillMaxHeight(),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(
                Modifier
                    .width(2.dp)
                    .height(14.dp)
                    .background(MaterialTheme.colorScheme.outlineVariant)
            )
            Box(
                Modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.outline)
            )
            if (!isLast) {
                Box(
                    Modifier
                        .width(2.dp)
                        .height(40.dp)
                        .background(MaterialTheme.colorScheme.outlineVariant)
                )
            }
        }

        Card(
            modifier = Modifier.fillMaxWidth().padding(bottom = 4.dp),
            shape = RoundedCornerShape(18.dp),
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
            ),
            elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
        ) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    Icons.Filled.Coffee,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(Modifier.width(10.dp))
                Column {
                    Text(
                        text = if (isNow) "Free period — right now" else "Free period",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = "H${gap.startHour}" +
                            (if (gap.hourCount > 1) "–H${gap.endHour}" else "") +
                            " · ${durationLabel(gap.durationMinutes)}" +
                            " · until ${gap.end.format(TIME_FMT)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f)
                    )
                }
            }
        }
    }
}

@Composable
private fun DoneForTodayCard(hasClassesToday: Boolean) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.secondaryContainer
        )
    ) {
        Row(Modifier.padding(20.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(
                imageVector = if (hasClassesToday) Icons.Filled.EventAvailable
                else Icons.Filled.School,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSecondaryContainer,
                modifier = Modifier.size(28.dp)
            )
            Spacer(Modifier.width(14.dp))
            Column {
                Text(
                    text = if (hasClassesToday) "All done for today" else "No classes today",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSecondaryContainer
                )
                Text(
                    text = if (hasClassesToday) {
                        "Enjoy the rest of your day."
                    } else {
                        "Nothing scheduled — the next one is on the card above."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.8f)
                )
            }
        }
    }
}
