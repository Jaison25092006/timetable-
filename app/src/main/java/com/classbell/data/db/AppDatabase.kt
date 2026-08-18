package com.classbell.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverter
import androidx.room.TypeConverters
import com.classbell.data.model.ClassType
import com.classbell.data.model.DayOfWeek

class Converters {
    @TypeConverter
    fun dayToString(day: DayOfWeek): String = day.name

    @TypeConverter
    fun stringToDay(raw: String): DayOfWeek =
        runCatching { DayOfWeek.valueOf(raw) }.getOrDefault(DayOfWeek.MON)

    @TypeConverter
    fun classTypeToString(type: ClassType): String = type.name

    @TypeConverter
    fun stringToClassType(raw: String): ClassType =
        runCatching { ClassType.valueOf(raw) }.getOrDefault(ClassType.AUTO)
}

@Database(
    entities = [
        TimetableEntity::class,
        ClassSlotEntity::class,
        MutedDayEntity::class,
        MutedClassEntity::class,
        ShareContactEntity::class
    ],
    version = 4,
    exportSchema = false
)
@TypeConverters(Converters::class)
abstract class AppDatabase : RoomDatabase() {

    abstract fun timetableDao(): TimetableDao

    abstract fun muteDao(): MuteDao

    abstract fun shareContactDao(): ShareContactDao

    companion object {
        @Volatile
        private var instance: AppDatabase? = null

        fun get(context: Context): AppDatabase =
            instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "classbell.db"
                )
                    // Room turns on PRAGMA foreign_keys itself, so deleting a
                    // timetable cascades to its class_slots.
                    .addMigrations(*ALL_MIGRATIONS)
                    .build()
                    .also { instance = it }
            }
    }
}
