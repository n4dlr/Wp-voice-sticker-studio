package com.example.data.database

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [
        StickerEntity::class,
        StickerPackEntity::class,
        PackStickerCrossRef::class,
        AudioClipEntity::class
    ],
    version = 1,
    exportSchema = false
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun stickerDao(): StickerDao
    abstract fun stickerPackDao(): StickerPackDao
    abstract fun audioClipDao(): AudioClipDao

    companion object {
        @Volatile
        private var INSTANCE: AppDatabase? = null

        fun getInstance(context: Context): AppDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "voice_sticker_studio.db"
                ).build().also { INSTANCE = it }
            }
        }
    }
}
