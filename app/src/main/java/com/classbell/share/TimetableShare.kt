package com.classbell.share

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Base64
import androidx.core.content.FileProvider
import com.classbell.data.db.decodePeriodStarts
import com.classbell.data.db.encodePeriodStarts
import com.classbell.data.model.ClassSlot
import com.classbell.data.model.ClassType
import com.classbell.data.model.DayOfWeek
import com.classbell.data.model.FullTimetable
import com.classbell.data.model.Periods
import com.classbell.data.model.TimetableInfo
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Offline sharing. A timetable becomes a small JSON document, which is either
 *
 *  - wrapped as `CBELL1:<base64>` — a single line you can paste into any chat, or
 *  - written to a `.json` file handed to the Android share sheet.
 *
 * No server is involved in either direction.
 */
object TimetableShare {

    /** Prefix + version, so a future format change can be detected on import. */
    private const val PREFIX = "CBELL1:"
    private const val FORMAT_VERSION = 1

    /* ---------------------------------------------------------------- */
    /*  Export                                                          */
    /* ---------------------------------------------------------------- */

    fun toJson(full: FullTimetable): String {
        val slots = JSONArray()
        full.slots.sortedWith(compareBy({ it.day.ordinal }, { it.hour })).forEach { slot ->
            slots.put(
                JSONObject()
                    .put("day", slot.day.name)
                    .put("hour", slot.hour)
                    .put("course", slot.course)
                    .put("batch", slot.batch)
                    .put("room", slot.room)
                    .put("type", slot.type.name)
            )
        }
        return JSONObject()
            .put("v", FORMAT_VERSION)
            .put("name", full.info.name)
            .put("owner", full.info.ownerLabel)
            .put("colorSeed", full.info.colorSeed)
            .put("periodStarts", encodePeriodStarts(full.info.periodStarts))
            .put("slots", slots)
            .toString(2)
    }

    /** The compact one-line code: `CBELL1:<base64 of the JSON>`. */
    fun toCode(full: FullTimetable): String {
        val bytes = toJson(full).toByteArray(Charsets.UTF_8)
        return PREFIX + Base64.encodeToString(bytes, Base64.NO_WRAP or Base64.URL_SAFE)
    }

    /* ---------------------------------------------------------------- */
    /*  Import                                                          */
    /* ---------------------------------------------------------------- */

    sealed interface ImportResult {
        data class Success(val info: TimetableInfo, val slots: List<ClassSlot>) : ImportResult
        data class Failure(val message: String) : ImportResult
    }

    /**
     * Accepts either a `CBELL1:` code or raw JSON, and tolerates surrounding
     * whitespace / newlines so pasting from a chat app works.
     */
    fun parse(raw: String): ImportResult {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return ImportResult.Failure("Nothing to import.")

        // The share sheet wraps the code in a short explanatory message, so the
        // prefix is often mid-string rather than at position 0.
        val prefixAt = trimmed.indexOf(PREFIX)

        if (prefixAt < 0) {
            if (!trimmed.startsWith("{")) {
                return ImportResult.Failure(
                    "Unrecognised code. It should start with \"$PREFIX\"."
                )
            }
            return runCatching { parseJson(trimmed) }
                .getOrElse { ImportResult.Failure("Could not read that timetable: ${it.message}") }
        }

        val rest = trimmed.substring(prefixAt + PREFIX.length)

        // Strict first: only the run of base64 characters directly after the
        // prefix, which stops at the newline before any trailing prose. Without
        // this, a message like "...<code>\n\nthanks!" concatenated "thanks" onto
        // the payload and the import failed.
        val strict = rest.takeWhile { it.isLetterOrDigit() || it == '-' || it == '_' || it == '=' }
        // Lenient fallback for clients that hard-wrap a long token, which the
        // strict scan would truncate.
        val lenient = rest.filterNot { it.isWhitespace() }

        val candidates = if (strict == lenient) listOf(strict) else listOf(strict, lenient)
        for (candidate in candidates) {
            if (candidate.isEmpty()) continue
            val decoded = runCatching {
                String(
                    Base64.decode(candidate, Base64.NO_WRAP or Base64.URL_SAFE),
                    Charsets.UTF_8
                )
            }.getOrNull() ?: continue
            val parsed = runCatching { parseJson(decoded) }.getOrNull() ?: continue
            if (parsed is ImportResult.Success) return parsed
        }

        return ImportResult.Failure("That code is damaged or incomplete.")
    }

    private fun parseJson(json: String): ImportResult {
        val root = JSONObject(json)

        val version = root.optInt("v", 1)
        if (version > FORMAT_VERSION) {
            return ImportResult.Failure("That timetable was made by a newer version of ClassBell.")
        }

        val name = root.optString("name").ifBlank { "Imported timetable" }
        val slotsJson = root.optJSONArray("slots") ?: JSONArray()

        val slots = buildList {
            for (i in 0 until slotsJson.length()) {
                val obj = slotsJson.optJSONObject(i) ?: continue
                val day = runCatching { DayOfWeek.valueOf(obj.optString("day")) }.getOrNull()
                    ?: continue
                val hour = obj.optInt("hour", -1)
                if (hour !in Periods.HOURS) continue
                val course = obj.optString("course").trim()
                if (course.isEmpty()) continue
                add(
                    ClassSlot(
                        day = day,
                        hour = hour,
                        course = course,
                        batch = obj.optString("batch").trim(),
                        room = obj.optString("room").trim(),
                        // Older exports have no "type" — AUTO reproduces the
                        // previous lab-detection behaviour exactly.
                        type = runCatching { ClassType.valueOf(obj.optString("type")) }
                            .getOrDefault(ClassType.AUTO)
                    )
                )
            }
        }

        if (slots.isEmpty()) return ImportResult.Failure("That timetable has no classes in it.")

        val info = TimetableInfo(
            name = name,
            ownerLabel = root.optString("owner"),
            colorSeed = root.optInt("colorSeed", name.hashCode()),
            // Imported timetables never start firing alarms on their own.
            alarmsEnabled = false,
            periodStarts = decodePeriodStarts(root.optString("periodStarts"))
        )
        return ImportResult.Success(info, slots)
    }

    /* ---------------------------------------------------------------- */
    /*  Android share sheet                                             */
    /* ---------------------------------------------------------------- */

    fun shareCode(context: Context, full: FullTimetable) {
        val send = Intent(Intent.ACTION_SEND)
            .setType("text/plain")
            .putExtra(Intent.EXTRA_SUBJECT, "ClassBell timetable: ${full.info.name}")
            .putExtra(
                Intent.EXTRA_TEXT,
                buildString {
                    appendLine("ClassBell timetable \"${full.info.name}\".")
                    appendLine("Open ClassBell -> Settings -> Import, and paste this code:")
                    appendLine()
                    append(toCode(full))
                }
            )
        context.startActivity(Intent.createChooser(send, "Share timetable"))
    }

    fun shareJsonFile(context: Context, full: FullTimetable) {
        val uri = writeJsonFile(context, full)
        val send = Intent(Intent.ACTION_SEND)
            .setType("application/json")
            .putExtra(Intent.EXTRA_STREAM, uri)
            .putExtra(Intent.EXTRA_SUBJECT, "ClassBell timetable: ${full.info.name}")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        context.startActivity(Intent.createChooser(send, "Share timetable file"))
    }

    /** Writes to `cacheDir/shared/`, which [FileProvider] exposes read-only. */
    private fun writeJsonFile(context: Context, full: FullTimetable): Uri {
        val dir = File(context.cacheDir, "shared").apply { mkdirs() }
        val safeName = full.info.name
            .replace(Regex("[^A-Za-z0-9 _-]"), "")
            .trim()
            .ifEmpty { "timetable" }
        val file = File(dir, "$safeName.classbell.json")
        file.writeText(toJson(full), Charsets.UTF_8)
        return FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
    }

    /** Reads a `.json` a friend sent, via the content resolver. */
    fun readFromUri(context: Context, uri: Uri): String? =
        runCatching {
            context.contentResolver.openInputStream(uri)?.use { stream ->
                stream.readBytes().toString(Charsets.UTF_8)
            }
        }.getOrNull()
}
