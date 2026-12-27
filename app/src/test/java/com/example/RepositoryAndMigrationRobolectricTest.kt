package com.example

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.core.storage.MediaStorageManager
import com.example.data.database.AppDatabase
import com.example.data.repository.AudioRepository
import com.example.data.repository.PackRepository
import com.example.data.repository.StickerRepository
import com.example.domain.model.AudioClip
import com.example.domain.model.ExportStatus
import com.example.domain.model.Sticker
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class RepositoryAndMigrationRobolectricTest {

    private fun makeSticker(
        id: String,
        src: File,
        prev: File,
        webp: File,
        audio: File?
    ): Sticker = Sticker(
        id = id, name = "Sticker $id", emojis = listOf("🎙️"),
        sourceImagePath = src.absolutePath,
        previewPath = prev.absolutePath,
        whatsappWebpPath = webp.absolutePath,
        audioClipId = null,
        audioPath = audio?.absolutePath,
        audioDurationMs = if (audio != null) 2_000L else 0L,
        audioFormatExt = if (audio != null) "opus" else null,
        aspectRatioId = "1_1", customWidth = 512, customHeight = 512, fitModeId = "fit",
        scale = 1f, offsetX = 0f, offsetY = 0f, rotationDegrees = 0f,
        flipHorizontal = false, flipVertical = false, transparentCanvas = true,
        backgroundColorArgb = 0, removeBackground = false, bgTolerance = 0.16f,
        borderWidthPx = 0, borderColorArgb = -1, cropToSquareOnExport = false,
        isAnimated = false, exportStatus = ExportStatus.READY,
        createdAt = 1L, updatedAt = 1L
    )

    @Test
    fun delete_refCountsSharedMediaAndCleansOrphanedAudio() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val storage = MediaStorageManager(context)
        val stickerRepo = StickerRepository(db.stickerDao(), db.stickerPackDao(), storage, db.audioClipDao())
        val packRepo = PackRepository(db.stickerPackDao(), db.stickerDao())
        val audioRepo = AudioRepository(db.audioClipDao(), storage, db.stickerDao())

        val sharedImg = storage.createStickerFile("shared", "png").apply { writeBytes(byteArrayOf(1, 2, 3)) }
        val sharedAudio = storage.createAudioFile("shared", "opus").apply { writeBytes(byteArrayOf(4, 5, 6)) }

        try {
            val pack = packRepo.createPack("Ref Pack", "Author")
            val s1 = makeSticker("s1", sharedImg, sharedImg, sharedImg, sharedAudio)
            val s2 = makeSticker("s2", sharedImg, sharedImg, sharedImg, sharedAudio)
            stickerRepo.save(s1)
            stickerRepo.save(s2)
            packRepo.addStickerToPack(pack.id, s1.id)
            packRepo.addStickerToPack(pack.id, s2.id)
            val versionBeforeDelete = packRepo.getPackWithStickers(pack.id)!!.imageDataVersion

            // Deleting s1 must KEEP shared image & audio and bump pack version
            stickerRepo.delete(s1.id)
            assertTrue(sharedImg.exists())
            assertTrue(sharedAudio.exists())
            assertTrue(packRepo.getPackWithStickers(pack.id)!!.imageDataVersion > versionBeforeDelete)

            // AudioClip referencing sharedAudio: deleting clip while s2 uses it keeps file
            audioRepo.save(
                AudioClip(
                    id = "clip1", name = "Shared", filePath = sharedAudio.absolutePath,
                    durationMs = 2_000L, sampleRate = 48_000, sizeBytes = 3L,
                    sourceType = "RECORDED", trimStartMs = 0L, trimEndMs = 2_000L,
                    volume = 1f, fadeInMs = 0L, fadeOutMs = 0L, normalize = false,
                    removeSilence = false, waveformPeaksCsv = "", createdAt = 1L
                )
            )
            audioRepo.delete("clip1")
            assertTrue("Audio still used by s2", sharedAudio.exists())

            // Deleting last sticker s2 removes both image and audio
            stickerRepo.delete(s2.id)
            assertFalse(sharedImg.exists())
            assertFalse(sharedAudio.exists())
        } finally {
            sharedImg.delete()
            sharedAudio.delete()
            db.close()
        }
    }

    @Test
    fun roomMigrations_1to4_preserveData() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dbName = "migration_test_${System.nanoTime()}.db"
        val dbFile = context.getDatabasePath(dbName)
        dbFile.parentFile?.mkdirs()

        // Create legacy v1 schema manually and insert a row
        val sqlDb = SQLiteDatabase.openOrCreateDatabase(dbFile, null)
        sqlDb.execSQL(
            """
            CREATE TABLE IF NOT EXISTS stickers (
                id TEXT NOT NULL PRIMARY KEY, name TEXT NOT NULL, emojisCsv TEXT NOT NULL,
                sourceImagePath TEXT NOT NULL, previewPath TEXT NOT NULL, whatsappWebpPath TEXT NOT NULL,
                audioClipId TEXT, audioPath TEXT, audioDurationMs INTEGER NOT NULL, audioFormatExt TEXT,
                aspectRatioId TEXT NOT NULL, customWidth INTEGER NOT NULL, customHeight INTEGER NOT NULL,
                fitModeId TEXT NOT NULL, scale REAL NOT NULL, offsetX REAL NOT NULL, offsetY REAL NOT NULL,
                rotationDegrees REAL NOT NULL, flipHorizontal INTEGER NOT NULL, flipVertical INTEGER NOT NULL,
                transparentCanvas INTEGER NOT NULL, backgroundColorArgb INTEGER NOT NULL,
                removeBackground INTEGER NOT NULL, bgTolerance REAL NOT NULL,
                borderWidthPx INTEGER NOT NULL, borderColorArgb INTEGER NOT NULL,
                cropToSquareOnExport INTEGER NOT NULL, isAnimated INTEGER NOT NULL,
                exportStatus TEXT NOT NULL, createdAt INTEGER NOT NULL, updatedAt INTEGER NOT NULL
            )
            """.trimIndent()
        )
        sqlDb.execSQL(
            """
            CREATE TABLE IF NOT EXISTS sticker_packs (
                id TEXT NOT NULL PRIMARY KEY, name TEXT NOT NULL, publisher TEXT NOT NULL,
                trayIconPath TEXT, isAnimated INTEGER NOT NULL, imageDataVersion INTEGER NOT NULL,
                exportStatus TEXT NOT NULL, createdAt INTEGER NOT NULL, updatedAt INTEGER NOT NULL
            )
            """.trimIndent()
        )
        sqlDb.execSQL(
            """
            CREATE TABLE IF NOT EXISTS pack_sticker_cross_ref (
                packId TEXT NOT NULL, stickerId TEXT NOT NULL, sortOrder INTEGER NOT NULL,
                PRIMARY KEY(packId, stickerId),
                FOREIGN KEY(packId) REFERENCES sticker_packs(id) ON DELETE CASCADE,
                FOREIGN KEY(stickerId) REFERENCES stickers(id) ON DELETE CASCADE
            )
            """.trimIndent()
        )
        sqlDb.execSQL("CREATE INDEX IF NOT EXISTS index_pack_sticker_cross_ref_packId ON pack_sticker_cross_ref (packId)")
        sqlDb.execSQL("CREATE INDEX IF NOT EXISTS index_pack_sticker_cross_ref_stickerId ON pack_sticker_cross_ref (stickerId)")
        sqlDb.execSQL(
            """
            CREATE TABLE IF NOT EXISTS audio_clips (
                id TEXT NOT NULL PRIMARY KEY, name TEXT NOT NULL, filePath TEXT NOT NULL,
                durationMs INTEGER NOT NULL, sampleRate INTEGER NOT NULL, sizeBytes INTEGER NOT NULL,
                sourceType TEXT NOT NULL, trimStartMs INTEGER NOT NULL, trimEndMs INTEGER NOT NULL,
                volume REAL NOT NULL, fadeInMs INTEGER NOT NULL, fadeOutMs INTEGER NOT NULL,
                normalize INTEGER NOT NULL, removeSilence INTEGER NOT NULL,
                waveformPeaksCsv TEXT NOT NULL, createdAt INTEGER NOT NULL
            )
            """.trimIndent()
        )
        sqlDb.execSQL(
            """
            INSERT INTO stickers VALUES (
                'old_1', 'Legacy', '😀', '/s', '/p', '/w', NULL, NULL, 0, NULL,
                '1_1', 512, 512, 'fit', 1.0, 0.0, 0.0, 0.0, 0, 0, 1, 0, 0, 0.16,
                0, -1, 0, 0, 'READY', 100, 100
            )
            """.trimIndent()
        )
        sqlDb.version = 1
        sqlDb.close()

        val migrated = Room.databaseBuilder(context, AppDatabase::class.java, dbName)
            .addMigrations(AppDatabase.MIGRATION_1_2, AppDatabase.MIGRATION_2_3, AppDatabase.MIGRATION_3_4)
            .allowMainThreadQueries()
            .build()
        try {
            runBlocking {
                val loaded = migrated.stickerDao().getById("old_1")
                assertEquals("Legacy", loaded?.name)
                assertEquals("none", loaded?.stickerShapeId)
                assertFalse(loaded?.isFavorite ?: true)
                assertEquals("", loaded?.tagsCsv)
            }
        } finally {
            migrated.close()
            dbFile.delete()
        }
    }
}
