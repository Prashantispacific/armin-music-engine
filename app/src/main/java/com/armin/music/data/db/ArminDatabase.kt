package com.armin.music.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [
        TrackEntity::class,
        PlayEventEntity::class,
        TransitionEntity::class,
        TasteVectorEntity::class,
    ],
    version = 1,
    exportSchema = true,
)
abstract class ArminDatabase : RoomDatabase() {
    abstract fun trackDao(): TrackDao
    abstract fun playEventDao(): PlayEventDao
    abstract fun transitionDao(): TransitionDao
    abstract fun tasteVectorDao(): TasteVectorDao

    companion object {
        private const val DATABASE_NAME = "armin.db"

        fun create(context: Context): ArminDatabase =
            Room.databaseBuilder(
                context.applicationContext,
                ArminDatabase::class.java,
                DATABASE_NAME,
            ).build()
    }
}
