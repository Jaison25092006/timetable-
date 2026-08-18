package com.classbell.ui.scan

import android.net.Uri
import com.classbell.data.model.ClassSlot
import com.classbell.data.model.ClassType
import com.classbell.data.model.DayOfWeek
import com.classbell.ocr.GridReconstructor

/** Where the scan flow currently is. */
sealed interface ScanStage {
    /** Nothing picked yet — offer camera / gallery. */
    data object Choose : ScanStage

    /** An image is selected; offer rotate / contrast before recognising. */
    data class Prepared(val uri: Uri, val rotation: Float, val boostContrast: Boolean) : ScanStage

    /** ML Kit is running. */
    data class Working(val uri: Uri) : ScanStage

    /** Recognised — the user must review before anything is saved. */
    data class Review(
        val rows: List<ScanRow>,
        val diagnostics: GridReconstructor.Diagnostics
    ) : ScanStage

    /** Nothing usable came back. */
    data class Failed(val diagnostics: GridReconstructor.Diagnostics?) : ScanStage
}

/**
 * One editable cell in the review screen.
 *
 * Everything is a plain String because the user is correcting OCR output — the
 * fields must accept whatever they type, including partial edits, and only get
 * validated at the point of saving.
 */
data class ScanRow(
    val day: DayOfWeek,
    val hour: Int,
    val course: String,
    val batch: String,
    val room: String,
    val type: ClassType = ClassType.AUTO,
    /** OCR found no course code here — worth a second look. */
    val flagged: Boolean = false,
    /** What OCR actually read, shown on demand so the user can compare. */
    val rawText: String = ""
) {
    val key: String get() = "${day.name}-$hour"

    fun toSlot(timetableId: Long) = ClassSlot(
        timetableId = timetableId,
        day = day,
        hour = hour,
        course = course.trim(),
        batch = batch.trim(),
        room = room.trim(),
        type = type
    )
}

/** Bridges the OCR result into editable rows. */
fun GridReconstructor.GridResult.toScanRows(): List<ScanRow> =
    cells.map { cell ->
        ScanRow(
            day = cell.day,
            hour = cell.hour,
            course = cell.parsed.course,
            batch = cell.parsed.batch,
            room = cell.parsed.room,
            flagged = cell.parsed.needsReview,
            rawText = cell.parsed.rawText
        )
    }
