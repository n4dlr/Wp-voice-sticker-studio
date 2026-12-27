package com.example.data.database

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        StickerEntity::class,
        StickerPackEntity::class,
        PackStickerCrossRef::class,
        AudioClipEntity::class
    ],
    version = 4,
    exportSchema = false
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun stickerDao(): StickerDao
    abstract fun stickerPackDao(): StickerPackDao
    abstract fun audioClipDao(): AudioClipDao

    companion object {
        @Volatile
        private var INSTANCE: AppDatabase? = null

        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE stickers ADD COLUMN stickerShapeId TEXT NOT NULL DEFAULT 'none'")
                db.execSQL("ALTER TABLE stickers ADD COLUMN borderFrameStyleId TEXT NOT NULL DEFAULT 'solid'")
                db.execSQL("ALTER TABLE stickers ADD COLUMN badgePresetId TEXT NOT NULL DEFAULT 'none'")
                db.execSQL("ALTER TABLE stickers ADD COLUMN badgeCustomText TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE stickers ADD COLUMN badgePositionId TEXT NOT NULL DEFAULT 'top_right'")
                db.execSQL("ALTER TABLE stickers ADD COLUMN captionText TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE stickers ADD COLUMN captionAnimationId TEXT NOT NULL DEFAULT 'none'")
                db.execSQL("ALTER TABLE stickers ADD COLUMN captionPositionId TEXT NOT NULL DEFAULT 'bottom'")
                db.execSQL("ALTER TABLE stickers ADD COLUMN captionColorArgb INTEGER NOT NULL DEFAULT -1")
            }
        }

        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE stickers ADD COLUMN isFavorite INTEGER NOT NULL DEFAULT 0")
            }
        }

        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE stickers ADD COLUMN tagsCsv TEXT NOT NULL DEFAULT ''")
            }
        }

        fun getInstance(context: Context): AppDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "voice_sticker_studio.db"
                )
                    .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4)
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
