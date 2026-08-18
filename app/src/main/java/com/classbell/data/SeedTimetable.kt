package com.classbell.data

import android.content.Context
import android.util.Log
import com.classbell.data.model.ClassSlot
import com.classbell.data.model.DayOfWeek
import com.classbell.data.model.Periods
import com.classbell.data.model.TimetableInfo

/**
 * The v1 hardcoded timetable, kept only so it can be seeded into Room on first
 * launch. Nothing else reads it — after the seed, all data is user-editable.
 */
object SeedTimetable {

    const val NAME = "My Timetable"

    private const val ASSEMBLY = "Assembly"
    private const val TOC = "23CS2046 Theory of Computation"
    private const val DSE = "23CS2024 Data Science Ecosystem"
    private const val DBMS = "23CS2013 Database Management Systems"
    private const val DBMS_LAB = "23CS2014 Database Management Systems Lab"
    private const val DSE_LAB = "23CS2025 Data Science Ecosystem Lab"
    private const val QC = "23CS2037 Quantum Computing"
    private const val WT = "23CS2048 Web Technology"
    private const val WT_LAB = "23CS2049 Web Technology Lab"
    private const val SIP = "SIP2912 Summer Internship Program"
    private const val SKILL_DEV = "21SE2008 Skill Development (Combined Class)"
    private const val MENTOR = "21SE2010 Mentor (Combined Class)"

    val SLOTS: List<ClassSlot> = listOf(
        // MON
        slot(DayOfWeek.MON, 1, ASSEMBLY),
        slot(DayOfWeek.MON, 2, TOC, "Batch 6 CSE", "CSLH007"),
        slot(DayOfWeek.MON, 3, DSE, "Batch 4", "CSLH007"),
        slot(DayOfWeek.MON, 7, DBMS, "Batch 2", "CSLH401"),
        slot(DayOfWeek.MON, 11, SIP, "Batch 8", "Lecture Hall I"),

        // TUE
        slot(DayOfWeek.TUE, 1, ASSEMBLY),
        slot(DayOfWeek.TUE, 2, DBMS, "Batch 2", "CSLH401"),
        slot(DayOfWeek.TUE, 3, QC, "Batch 1", "CSLH006"),
        slot(DayOfWeek.TUE, 4, DBMS_LAB, "Batch 4 CTC II", "Lab 12"),
        slot(DayOfWeek.TUE, 5, DBMS_LAB, "Batch 4 CTC II", "Lab 12"),
        slot(DayOfWeek.TUE, 7, TOC, "Batch 6 CSE", "CSLH007"),
        slot(DayOfWeek.TUE, 8, WT, "Batch 1", "CSLH006"),

        // WED
        slot(DayOfWeek.WED, 1, ASSEMBLY),
        slot(DayOfWeek.WED, 2, DSE, "Batch 4", "CSLH007"),
        slot(DayOfWeek.WED, 4, WT_LAB, "Batch 4", "IOT Lab"),
        slot(DayOfWeek.WED, 5, WT_LAB, "Batch 4", "IOT Lab"),

        // THU
        slot(DayOfWeek.THU, 1, ASSEMBLY),
        slot(DayOfWeek.THU, 2, TOC, "Batch 6 CSE", "CSLH007"),
        slot(DayOfWeek.THU, 3, DBMS, "Batch 2", "CSLH401"),
        slot(DayOfWeek.THU, 4, DSE_LAB, "Batch 4 CTC II", "Lab 10"),
        slot(DayOfWeek.THU, 5, DSE_LAB, "Batch 4 CTC II", "Lab 10"),
        slot(DayOfWeek.THU, 7, QC, "Batch 1", "CSLH006"),
        slot(DayOfWeek.THU, 8, WT, "Batch 1", "CSLH006"),

        // FRI
        slot(DayOfWeek.FRI, 1, ASSEMBLY),
        slot(DayOfWeek.FRI, 2, WT, "Batch 1", "CSLH006"),
        slot(DayOfWeek.FRI, 3, QC, "Batch 1", "CSLH006"),
        slot(DayOfWeek.FRI, 7, DSE, "Batch 4", "CSLH007"),
        slot(DayOfWeek.FRI, 8, SKILL_DEV, "Batch 33", "CSLH007"),
        slot(DayOfWeek.FRI, 9, MENTOR, "Batch 128", "Lecture Hall I")
    )

    private fun slot(
        day: DayOfWeek,
        hour: Int,
        course: String,
        batch: String = "",
        room: String = ""
    ) = ClassSlot(day = day, hour = hour, course = course, batch = batch, room = room)

    val INFO: TimetableInfo
        get() = TimetableInfo(
            name = NAME,
            ownerLabel = "Me",
            colorSeed = NAME.hashCode(),
            alarmsEnabled = true,
            periodStarts = Periods.DEFAULT_STARTS
        )
}

/**
 * Runs exactly once, guarded by a SharedPreferences flag, so the v1 hardcoded
 * timetable survives the upgrade to the multi-timetable database.
 */
object FirstLaunchSeed {

    private const val PREFS = "classbell_prefs"
    private const val KEY_SEEDED = "seeded_v1_timetable"

    suspend fun runIfNeeded(context: Context, repository: TimetableRepository): Boolean {
        val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (prefs.getBoolean(KEY_SEEDED, false)) return false

        // Belt and braces: never seed on top of existing data.
        if (repository.timetableCountNow() > 0) {
            prefs.edit().putBoolean(KEY_SEEDED, true).apply()
            return false
        }

        repository.insertFull(SeedTimetable.INFO, SeedTimetable.SLOTS)
        prefs.edit().putBoolean(KEY_SEEDED, true).apply()
        Log.i("ClassBell/Seed", "Seeded '${SeedTimetable.NAME}' with ${SeedTimetable.SLOTS.size} slots")
        return true
    }
}
