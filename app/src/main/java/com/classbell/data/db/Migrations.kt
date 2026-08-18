package com.classbell.data.db

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/**
 * v1 -> v2
 *  - `timetables.leadMinutes`  : per-timetable notification lead time (NULL = global default)
 *  - `class_slots.type`        : AUTO / LECTURE / LAB, selects the alert profile
 *  - `muted_days`              : whole days silenced without deleting data
 *  - `muted_classes`           : single class instances cancelled for one date
 *
 * Existing rows keep working: leadMinutes defaults to NULL (so they follow the
 * global default, which starts at the old hardcoded 2 minutes) and type defaults
 * to 'AUTO' (which detects labs by name, matching the previous behaviour).
 */
val MIGRATION_1_2 = object : Migration(1, 2) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE timetables ADD COLUMN leadMinutes INTEGER DEFAULT NULL")
        db.execSQL("ALTER TABLE class_slots ADD COLUMN type TEXT NOT NULL DEFAULT 'AUTO'")

        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS muted_days (
                epochDay INTEGER NOT NULL,
                PRIMARY KEY(epochDay)
            )
            """.trimIndent()
        )

        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS muted_classes (
                epochDay INTEGER NOT NULL,
                timetableId INTEGER NOT NULL,
                day TEXT NOT NULL,
                hour INTEGER NOT NULL,
                PRIMARY KEY(epochDay, timetableId, day, hour)
            )
            """.trimIndent()
        )
        db.execSQL(
            "CREATE INDEX IF NOT EXISTS index_muted_classes_epochDay ON muted_classes (epochDay)"
        )
    }
}

/**
 * v2 -> v3
 *  - `share_contacts` : hand-typed numbers for the "Share class" quick picks.
 *
 * Purely additive; nothing existing changes. The table is deliberately its own
 * thing rather than a contacts-permission read, so the address book is never
 * touched.
 */
val MIGRATION_2_3 = object : Migration(2, 3) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS share_contacts (
                id INTEGER NOT NULL PRIMARY KEY AUTOINCREMENT,
                label TEXT NOT NULL,
                phone TEXT NOT NULL,
                createdAt INTEGER NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL(
            "CREATE UNIQUE INDEX IF NOT EXISTS index_share_contacts_phone " +
                "ON share_contacts (phone)"
        )
    }
}

/**
 * v3 -> v4
 *  - `timetables.soundUri` : per-timetable alert sound, chosen with the system
 *    ringtone picker and stored as a content URI. NULL = use the lecture/lab
 *    profile's sound from Settings.
 */
val MIGRATION_3_4 = object : Migration(3, 4) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE timetables ADD COLUMN soundUri TEXT DEFAULT NULL")
    }
}

val ALL_MIGRATIONS = arrayOf(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4)
