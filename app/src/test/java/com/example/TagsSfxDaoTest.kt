package com.example

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.database.AppDatabase
import com.example.data.database.StickerEntity
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class TagsSfxDaoTest {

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
    fun stickerTags_persistRoundTripInRoomV4() = runBlocking {
        val now = System.currentTimeMillis()
        db.stickerDao().upsert(
            StickerEntity(
                id = "tag_1", name = "Airhorn Laugh", emojisCsv = "📯,😂",
                sourceImagePath = "/src", previewPath = "/prev", whatsappWebpPath = "/wa.webp",
                audioClipId = null, audioPath = "/a.wav", audioDurationMs = 2_400L, audioFormatExt = "wav",
                aspectRatioId = "1:1", customWidth = 512, customHeight = 512, fitModeId = "fit",
                scale = 1f, offsetX = 0f, offsetY = 0f, rotationDegrees = 0f,
                flipHorizontal = false, flipVertical = false, transparentCanvas = true,
                backgroundColorArgb = 0, removeBackground = false, bgTolerance = 0.16f,
                borderWidthPx = 4, borderColorArgb = -1, cropToSquareOnExport = false,
                isAnimated = false, exportStatus = "READY", createdAt = now, updatedAt = now,
                tagsCsv = "Funny,Hype,Meme"
            )
        )
        val loaded = db.stickerDao().getById("tag_1")?.toDomain()
        assertEquals(listOf("Funny", "Hype", "Meme"), loaded?.tags)
    }
}
