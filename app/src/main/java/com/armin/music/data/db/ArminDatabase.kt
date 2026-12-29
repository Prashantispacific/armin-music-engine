package com.armin.music.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        TrackEntity::class,
        PlayEventEntity::class,
        TransitionEntity::class,
        TasteVectorEntity::class,
    ],
    version = 2,
    exportSchema = true,
)
abstract class ArminDatabase : RoomDatabase() {
    abstract fun trackDao(): TrackDao
    abstract fun playEventDao(): PlayEventDao
    abstract fun transitionDao(): TransitionDao
    abstract fun tasteVectorDao(): TasteVectorDao

    companion object {
        private const val DATABASE_NAME = "armin.db"

        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE play_events ADD COLUMN listenedMs INTEGER NOT NULL DEFAULT 0",
                )
            }
        }

        fun create(context: Context): ArminDatabase =
            Room.databaseBuilder(
                context.applicationContext,
                ArminDatabase::class.java,
                DATABASE_NAME,
            )
                .addMigrations(MIGRATION_1_2)
                .build()
    }
}
