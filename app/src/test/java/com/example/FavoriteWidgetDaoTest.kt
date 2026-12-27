package com.example

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.database.AppDatabase
import com.example.data.database.StickerEntity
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
class FavoriteWidgetDaoTest {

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

    private fun baseSticker(id: String, audioPath: String?, updatedAt: Long, isFavorite: Boolean = false) =
        StickerEntity(
            id = id, name = id, emojisCsv = "🎙️", sourceImagePath = "/src/$id",
            previewPath = "/prev/$id", whatsappWebpPath = "/wa/$id.webp", audioClipId = if (audioPath != null) "c_$id" else null,
            audioPath = audioPath, audioDurationMs = if (audioPath != null) 2_000L else 0L,
            audioFormatExt = if (audioPath != null) "wav" else null,
            aspectRatioId = "1:1", customWidth = 512, customHeight = 512, fitModeId = "fit",
            scale = 1f, offsetX = 0f, offsetY = 0f, rotationDegrees = 0f,
            flipHorizontal = false, flipVertical = false, transparentCanvas = true,
            backgroundColorArgb = 0, removeBackground = false, bgTolerance = 0.16f,
            borderWidthPx = 4, borderColorArgb = -1, cropToSquareOnExport = false,
            isAnimated = false, exportStatus = "READY", createdAt = updatedAt, updatedAt = updatedAt,
            isFavorite = isFavorite
        )

    @Test
    fun topWidgetStickers_prioritizesFavoritesAndSkipsSilentStickers() = runBlocking {
        val dao = db.stickerDao()
        dao.upsert(baseSticker("silent_fav", null, 5000L, isFavorite = true))
        dao.upsert(baseSticker("recent_plain", "/a/1.wav", 4000L, isFavorite = false))
        dao.upsert(baseSticker("older_plain_2", "/a/2.wav", 3000L, isFavorite = false))
        dao.upsert(baseSticker("oldest_fav", "/a/3.wav", 1000L, isFavorite = false))
        dao.upsert(baseSticker("mid_plain", "/a/4.wav", 2000L, isFavorite = false))

        dao.setFavorite("oldest_fav", true, 1500L)
        val top = dao.getTopWidgetStickers(4)

        assertEquals(4, top.size)
        assertEquals("oldest_fav", top.first().id)
        assertTrue(top.first().isFavorite)
        assertEquals(listOf("oldest_fav", "recent_plain", "older_plain_2", "mid_plain"), top.map { it.id })
    }
}
