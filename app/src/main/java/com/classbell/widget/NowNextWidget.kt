package com.classbell.widget

import android.content.Context
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.width
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import com.classbell.data.ServiceLocator
import com.classbell.data.activeScheduleNow
import com.classbell.data.settings.AppSettings
import com.classbell.ui.Occurrence
import com.classbell.ui.TIME_FMT
import com.classbell.ui.liveAt
import com.classbell.ui.nextAfter
import com.classbell.ui.nextOccurrence
import com.classbell.ui.occurrencesOn
import com.classbell.ui.shortCountdown
import com.classbell.ui.theme.SubjectColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.LocalDateTime

/**
 * Home-screen widget showing the class happening now, or the next one up.
 *
 * Reads exactly the same [com.classbell.data.ActiveSchedule] the notifications
 * use, so a muted day or a cancelled class disappears from here too. Refreshed on
 * a minute-level cadence (see [WidgetRefresh]) — deliberately *not* tied to the
 * exact alarms, since a widget countdown does not need second precision.
 */
class NowNextWidget : GlanceAppWidget() {

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val state = withContext(Dispatchers.IO) { loadState(context) }

        provideContent {
            GlanceTheme {
                WidgetBody(state)
            }
        }
    }

    private fun loadState(context: Context): WidgetState {
        val repository = ServiceLocator.repository(context)
        val settings = AppSettings.get(context)
        val schedule = repository.activeScheduleNow(settings)
        val now = LocalDateTime.now()

        if (schedule.isEmpty) return WidgetState.Empty(dayMuted = false)

        val today = now.toLocalDate()
        val todays = schedule.timetables.occurrencesOn(
            today,
            schedule.defaultLeadMinutes,
            schedule.mutes
        )

        val live = todays.liveAt(now)
        if (live != null) return WidgetState.Live(live.toCard(now, isLive = true))

        val nextToday = todays.nextAfter(now)
        if (nextToday != null) return WidgetState.Next(nextToday.toCard(now, isLive = false))

        // Nothing left today — say so, but mention the next day's first class.
        val upcoming = schedule.timetables.nextOccurrence(
            now,
            schedule.defaultLeadMinutes,
            schedule.mutes
        )
        return WidgetState.Empty(
            dayMuted = schedule.mutes.isDayMuted(today),
            nextLater = upcoming?.let {
                "${com.classbell.ui.friendlyDate(it.date)} · ${it.start.format(TIME_FMT)} ${it.course}"
            }
        )
    }
}

/* ------------------------------------------------------------------ */
/*  State                                                             */
/* ------------------------------------------------------------------ */

internal data class WidgetCard(
    val course: String,
    val hourLabel: String,
    val timeRange: String,
    val detail: String,
    val countdown: String,
    val accentArgb: Int,
    val timetableName: String
)

internal sealed interface WidgetState {
    data class Live(val card: WidgetCard) : WidgetState
    data class Next(val card: WidgetCard) : WidgetState
    data class Empty(val dayMuted: Boolean, val nextLater: String? = null) : WidgetState
}

private fun Occurrence.toCard(now: LocalDateTime, isLive: Boolean): WidgetCard {
    // The widget lives on the launcher, whose background we cannot know, so pick
    // the light-scheme accent: it reads well on both light and dark wallpapers.
    val accent = SubjectColors.paletteFor(course, dark = false).accent
    return WidgetCard(
        course = course,
        hourLabel = if (block.isMultiHour) {
            "H${block.startHour}–H${block.endHour}"
        } else {
            "H${block.startHour}"
        },
        timeRange = "${start.format(TIME_FMT)} – ${end.format(TIME_FMT)}",
        detail = listOf(batch, room).filter { it.isNotBlank() }.joinToString(" · "),
        countdown = if (isLive) "now" else shortCountdown(now, start),
        accentArgb = accent.toArgbInt(),
        timetableName = timetableName
    )
}

private fun Color.toArgbInt(): Int {
    val a = (alpha * 255f + 0.5f).toInt() shl 24
    val r = (red * 255f + 0.5f).toInt() shl 16
    val g = (green * 255f + 0.5f).toInt() shl 8
    val b = (blue * 255f + 0.5f).toInt()
    return a or r or g or b
}

/* ------------------------------------------------------------------ */
/*  UI                                                                */
/* ------------------------------------------------------------------ */

@androidx.compose.runtime.Composable
private fun WidgetBody(state: WidgetState) {
    Row(
        modifier = GlanceModifier
            .fillMaxSize()
            .background(GlanceTheme.colors.widgetBackground)
            .cornerRadius(20.dp)
            // Tapping anywhere opens the app on Home.
            .clickable(openHomeAction())
    ) {
        when (state) {
            is WidgetState.Live -> CardBody(state.card, badge = "NOW")
            is WidgetState.Next -> CardBody(state.card, badge = "UP NEXT")
            is WidgetState.Empty -> EmptyBody(state)
        }
    }
}

@androidx.compose.runtime.Composable
private fun CardBody(card: WidgetCard, badge: String) {
    val accent = ColorProvider(Color(card.accentArgb))

    // Subject-coloured accent strip down the left edge.
    Column(
        modifier = GlanceModifier
            .width(6.dp)
            .fillMaxSize()
            .background(accent)
    ) {}

    Column(
        modifier = GlanceModifier.fillMaxSize().padding(12.dp)
    ) {
        Row(
            modifier = GlanceModifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = badge,
                style = TextStyle(
                    color = accent,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold
                )
            )
            Spacer(GlanceModifier.width(8.dp))
            Text(
                text = card.hourLabel,
                style = TextStyle(
                    color = GlanceTheme.colors.onSurfaceVariant,
                    fontSize = 11.sp
                )
            )
        }

        Spacer(GlanceModifier.height(4.dp))

        Text(
            text = card.course,
            maxLines = 2,
            style = TextStyle(
                color = GlanceTheme.colors.onSurface,
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold
            )
        )

        Spacer(GlanceModifier.height(4.dp))

        Text(
            text = card.countdown,
            style = TextStyle(
                color = ColorProvider(Color(card.accentArgb)),
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold
            )
        )

        Spacer(GlanceModifier.height(2.dp))

        Text(
            text = card.timeRange,
            style = TextStyle(color = GlanceTheme.colors.onSurfaceVariant, fontSize = 12.sp)
        )

        if (card.detail.isNotBlank()) {
            Text(
                text = card.detail,
                maxLines = 1,
                style = TextStyle(color = GlanceTheme.colors.onSurfaceVariant, fontSize = 12.sp)
            )
        }
    }
}

@androidx.compose.runtime.Composable
private fun EmptyBody(state: WidgetState.Empty) {
    Column(
        modifier = GlanceModifier.fillMaxSize().padding(14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = if (state.dayMuted) "Today is muted 🔇" else "No more classes today 🎉",
            style = TextStyle(
                color = GlanceTheme.colors.onSurface,
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold
            )
        )
        if (state.nextLater != null) {
            Spacer(GlanceModifier.height(6.dp))
            Text(
                text = "Next: ${state.nextLater}",
                maxLines = 2,
                style = TextStyle(color = GlanceTheme.colors.onSurfaceVariant, fontSize = 12.sp)
            )
        }
    }
}
