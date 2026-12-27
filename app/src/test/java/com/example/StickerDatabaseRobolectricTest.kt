package com.example

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.database.AppDatabase
import com.example.data.database.AudioClipEntity
import com.example.data.database.PackStickerCrossRef
import com.example.data.database.StickerEntity
import com.example.data.database.StickerPackEntity
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class StickerDatabaseRobolectricTest {

    private lateinit var db: AppDatabase

    @Before
    fun setup() {
        db = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext(),
            AppDatabase::class.java
        ).allowMainThreadQueries().build()
    }

    @After
    fun teardown() {
        db.close()
    }

    @Test
    fun stickersPacksAndAudioClips_crudAndOrderingWork() = runBlocking {
        val now = System.currentTimeMillis()
        val s1 = StickerEntity(
            id = "s1", name = "First", emojisCsv = "😀", sourceImagePath = "/src1",
            previewPath = "/prev1", whatsappWebpPath = "/wa1.webp", audioClipId = "a1",
            audioPath = "/a1.opus", audioDurationMs = 3_200L, audioFormatExt = "opus",
            aspectRatioId = "1:1", customWidth = 512, customHeight = 512, fitModeId = "fit",
            scale = 1f, offsetX = 0f, offsetY = 0f, rotationDegrees = 0f,
            flipHorizontal = false, flipVertical = false, transparentCanvas = true,
            backgroundColorArgb = 0, removeBackground = false, bgTolerance = 0.16f,
            borderWidthPx = 4, borderColorArgb = -1, cropToSquareOnExport = false,
            isAnimated = false, exportStatus = "READY", createdAt = now, updatedAt = now
        )
        val s2 = s1.copy(id = "s2", name = "Second", updatedAt = now + 10)
        db.stickerDao().upsert(s1)
        db.stickerDao().upsert(s2)

        val pack = StickerPackEntity(
            id = "p1", name = "My Voice Pack", publisher = "Studio",
            trayIconPath = "/tray.png", isAnimated = false, imageDataVersion = 1,
            exportStatus = "DRAFT", createdAt = now, updatedAt = now
        )
        db.stickerPackDao().upsert(pack)
        db.stickerPackDao().insertCrossRef(PackStickerCrossRef("p1", "s2", 0))
        db.stickerPackDao().insertCrossRef(PackStickerCrossRef("p1", "s1", 1))

        val ordered = db.stickerPackDao().getStickersInPack("p1")
        assertEquals(listOf("s2", "s1"), ordered.map { it.id })

        db.audioClipDao().upsert(
            AudioClipEntity(
                id = "a1", name = "Laugh", filePath = "/a1.wav", durationMs = 2_400L,
                sampleRate = 48_000, sizeBytes = 230_400L, sourceType = "RECORDED",
                trimStartMs = 0L, trimEndMs = 2_400L, volume = 1f, fadeInMs = 100L,
                fadeOutMs = 100L, normalize = true, removeSilence = false,
                waveformPeaksCsv = "0.2,0.8,0.5", createdAt = now
            )
        )
        assertEquals(1, db.audioClipDao().observeCount().first())

        db.stickerDao().deleteById("s2")
        val afterDelete = db.stickerPackDao().getStickersInPack("p1")
        assertEquals(listOf("s1"), afterDelete.map { it.id })
        assertTrue(db.stickerDao().observeAll().first().size == 1)
    }
}
