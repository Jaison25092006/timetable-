package com.classbell.ui.week

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CalendarViewWeek
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.classbell.data.TimetableRepository
import com.classbell.data.model.ClassBlock
import com.classbell.data.model.DayOfWeek
import com.classbell.data.model.Periods
import com.classbell.data.model.collapseToBlocks
import com.classbell.ui.TIME_FMT
import com.classbell.ui.components.EmptyState
import com.classbell.ui.components.SectionHeader
import com.classbell.ui.rememberNowValue
import com.classbell.ui.share.ShareClassSheet
import com.classbell.ui.share.ShareRequest
import com.classbell.ui.share.toShareRequest
import com.classbell.ui.theme.subjectPalette
import kotlinx.coroutines.flow.flowOf

private val HOUR_ROW_HEIGHT = 78.dp
private val DAY_COLUMN_WIDTH = 152.dp
private val TIME_GUTTER_WIDTH = 56.dp

/**
 * Weekly grid: hours down the side, days across. Horizontally scrollable so the
 * columns stay readable on a phone instead of squeezing to nothing.
 */
@Composable
fun WeekScreen(
    repository: TimetableRepository,
    contentPadding: PaddingValues,
    onManageShareContacts: () -> Unit
) {
    val summariesFlow = remember(repository) { repository.observeSummaries() }
    val summaries by summariesFlow.collectAsStateWithLifecycle(initialValue = emptyList())
    val now = rememberNowValue(30_000L)
    val today = DayOfWeek.of(now.toLocalDate())

    var selectedId by remember { mutableStateOf<Long?>(null) }
    var shareRequest by remember { mutableStateOf<ShareRequest?>(null) }

    // Default to the first armed timetable, else the first one that exists.
    // NOTE: every composable call (remember / collectAsStateWithLifecycle) has to
    // happen *before* the empty-state early return below. Putting state calls
    // after a conditional return leaves them out of the slot table on the first
    // composition, and the flow they set up then never starts collecting.
    val activeId: Long? = selectedId
        ?: summaries.firstOrNull { it.info.alarmsEnabled }?.info?.id
        ?: summaries.firstOrNull()?.info?.id

    val fullFlow = remember(activeId) {
        if (activeId == null) flowOf(null) else repository.observeFull(activeId)
    }
    val full by fullFlow.collectAsStateWithLifecycle(initialValue = null)

    val blocksByDay = remember(full) {
        full?.slots?.collapseToBlocks()?.groupBy { it.day }.orEmpty()
    }

    if (summaries.isEmpty()) {
        Box(
            modifier = Modifier.fillMaxSize().padding(contentPadding),
            contentAlignment = Alignment.Center
        ) {
            EmptyState(
                icon = Icons.Filled.CalendarViewWeek,
                title = "Nothing to show yet",
                message = "Create a timetable and its week will appear here, colour-coded by subject."
            )
        }
        return
    }

    val info = full?.info
    val showSaturday = blocksByDay[DayOfWeek.SAT].orEmpty().isNotEmpty()
    val days = if (showSaturday) DayOfWeek.WEEKDAYS + DayOfWeek.SAT else DayOfWeek.WEEKDAYS

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(
                top = contentPadding.calculateTopPadding(),
                bottom = contentPadding.calculateBottomPadding()
            )
    ) {
        if (summaries.size > 1) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                summaries.forEach { summary ->
                    FilterChip(
                        selected = summary.info.id == activeId,
                        onClick = { selectedId = summary.info.id },
                        label = { Text(summary.info.name) }
                    )
                }
            }
        } else {
            SectionHeader(
                text = info?.name.orEmpty(),
                modifier = Modifier.padding(horizontal = 16.dp)
            )
        }

        val horizontal = rememberScrollState()
        val vertical = rememberScrollState()

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 12.dp)
                .horizontalScroll(horizontal)
        ) {
            // Sticky-ish header row of day names.
            Row(Modifier.padding(bottom = 6.dp)) {
                Spacer(Modifier.width(TIME_GUTTER_WIDTH))
                days.forEach { day ->
                    val isToday = day == today
                    Surface(
                        modifier = Modifier.width(DAY_COLUMN_WIDTH).padding(horizontal = 3.dp),
                        shape = RoundedCornerShape(10.dp),
                        color = if (isToday) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.surfaceVariant
                    ) {
                        Text(
                            text = day.shortLabel,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            textAlign = TextAlign.Center,
                            color = if (isToday) MaterialTheme.colorScheme.onPrimary
                            else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp)
                        )
                    }
                }
            }

            Column(Modifier.verticalScroll(vertical)) {
                Periods.HOURS.forEach { hour ->
                    Row(Modifier.height(HOUR_ROW_HEIGHT)) {
                        // Time gutter
                        Column(
                            modifier = Modifier.width(TIME_GUTTER_WIDTH).padding(end = 6.dp),
                            horizontalAlignment = Alignment.End
                        ) {
                            Text(
                                text = info?.startOf(hour)?.format(TIME_FMT) ?: "--:--",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = "H$hour",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        days.forEach { day ->
                            val block = blocksByDay[day].orEmpty()
                                .firstOrNull { hour in it.startHour..it.endHour }
                            WeekCell(
                                block = block,
                                hour = hour,
                                // Tapping a cell shares that class.
                                onClick = if (block != null && info != null) {
                                    { shareRequest = block.toShareRequest(info) }
                                } else {
                                    null
                                },
                                modifier = Modifier
                                    .width(DAY_COLUMN_WIDTH)
                                    .padding(horizontal = 3.dp, vertical = 3.dp)
                            )
                        }
                    }
                }
                Spacer(Modifier.height(24.dp))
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
            }
        )
    }
}

@Composable
private fun WeekCell(
    block: ClassBlock?,
    hour: Int,
    onClick: (() -> Unit)?,
    modifier: Modifier = Modifier
) {
    if (block == null) {
        Box(
            modifier = modifier
                .fillMaxSize()
                .clip(RoundedCornerShape(12.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f))
        )
        return
    }

    val palette = subjectPalette(block.course)
    val isContinuation = hour > block.startHour

    Box(
        modifier = modifier
            .fillMaxSize()
            .clip(RoundedCornerShape(12.dp))
            .background(
                if (isContinuation) palette.container.copy(alpha = 0.6f) else palette.container
            )
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
    ) {
        Box(
            Modifier
                .fillMaxHeight()
                .width(4.dp)
                .background(palette.accent)
        )
        Column(Modifier.padding(start = 10.dp, top = 6.dp, end = 6.dp, bottom = 6.dp)) {
            if (isContinuation) {
                Text(
                    text = "↑ continues",
                    style = MaterialTheme.typography.labelSmall,
                    color = palette.onContainer.copy(alpha = 0.75f)
                )
            } else {
                Text(
                    text = block.course,
                    style = MaterialTheme.typography.labelLarge,
                    color = palette.onContainer,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis
                )
                val detail = listOf(block.batch, block.room).filter { it.isNotBlank() }
                if (detail.isNotEmpty()) {
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = detail.joinToString(" · "),
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.onContainer.copy(alpha = 0.8f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}
