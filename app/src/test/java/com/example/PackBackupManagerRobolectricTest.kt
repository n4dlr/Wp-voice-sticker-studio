package com.example

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.core.storage.MediaStorageManager
import com.example.core.storage.PackBackupManager
import com.example.data.database.AppDatabase
import com.example.data.repository.AudioRepository
import com.example.data.repository.PackRepository
import com.example.data.repository.StickerRepository
import com.example.domain.model.ExportStatus
import com.example.domain.model.Sticker
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class PackBackupManagerRobolectricTest {

    private lateinit var context: Context
    private lateinit var db: AppDatabase
    private lateinit var storage: MediaStorageManager
    private lateinit var stickerRepo: StickerRepository
    private lateinit var packRepo: PackRepository
    private lateinit var audioRepo: AudioRepository
    private lateinit var backupManager: PackBackupManager

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        storage = MediaStorageManager(context)
        stickerRepo = StickerRepository(db.stickerDao(), db.stickerPackDao(), storage)
        packRepo = PackRepository(db.stickerPackDao(), db.stickerDao())
        audioRepo = AudioRepository(db.audioClipDao(), storage)
        backupManager = PackBackupManager(context, storage, packRepo, stickerRepo, audioRepo)
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun backupRoundTrip_preservesPackMetadataStylesBadgesCaptionsAndRemapsIds() = runBlocking {
        val imgFile = storage.createStickerFile("test_wa", "webp").apply { writeBytes(byteArrayOf(1, 2, 3, 4)) }
        val prevFile = storage.createStickerFile("test_prev", "png").apply { writeBytes(byteArrayOf(5, 6, 7, 8)) }
        val audFile = storage.createAudioFile("test_aud", "opus").apply { writeBytes(byteArrayOf(9, 10, 11, 12)) }

        val origSticker = Sticker(
            id = "stk_orig_1",
            name = "Big Laugh",
            emojis = listOf("😂", "🔥"),
            sourceImagePath = prevFile.absolutePath,
            previewPath = prevFile.absolutePath,
            whatsappWebpPath = imgFile.absolutePath,
            audioClipId = null,
            audioPath = audFile.absolutePath,
            audioDurationMs = 2_400L,
            audioFormatExt = "opus",
            aspectRatioId = "1_1",
            customWidth = 512,
            customHeight = 512,
            fitModeId = "fit",
            scale = 1.2f,
            offsetX = 0f,
            offsetY = 0f,
            rotationDegrees = 0f,
            flipHorizontal = false,
            flipVertical = false,
            transparentCanvas = true,
            backgroundColorArgb = 0,
            removeBackground = false,
            bgTolerance = 0.16f,
            borderWidthPx = 10,
            borderColorArgb = -1,
            cropToSquareOnExport = false,
            isAnimated = false,
            exportStatus = ExportStatus.READY,
            createdAt = 100L,
            updatedAt = 200L,
            stickerShapeId = "comic_burst",
            borderFrameStyleId = "neon_glow",
            badgePresetId = "lol",
            badgeCustomText = "HA!",
            badgePositionId = "top_left",
            captionText = "No way bro",
            captionAnimationId = "karaoke",
            captionPositionId = "bottom",
            captionColorArgb = -12345
        )
        stickerRepo.save(origSticker)
        val origPack = packRepo.createPack("Reaction Gold", "Studio Author")
        packRepo.addStickerToPack(origPack.id, origSticker.id)

        val fullPack = packRepo.getPackWithStickers(origPack.id)!!
        val out = ByteArrayOutputStream()
        val exportSummary = backupManager.writeArchive(listOf(fullPack), out)
        assertEquals(1, exportSummary.packCount)
        assertEquals(1, exportSummary.stickerCount)
        assertTrue(exportSummary.bytesWritten > 0L)

        // Import into the same DB and verify fresh IDs + intact style/caption metadata
        val importSummary = backupManager.readArchive(ByteArrayInputStream(out.toByteArray()))
        assertEquals(1, importSummary.importedPacks)
        assertEquals(1, importSummary.importedStickers)
        assertEquals(1, importSummary.importedAudioClips)
        assertEquals(0, importSummary.skippedFiles)

        val allPacks = packRepo.allPacks.first()
        assertEquals(2, allPacks.size)
        val restoredPack = allPacks.first { it.id != origPack.id }
        assertEquals("Reaction Gold", restoredPack.name)
        assertEquals("Studio Author", restoredPack.publisher)
        assertEquals(1, restoredPack.stickers.size)

        val restoredSticker = restoredPack.stickers.first()
        assertNotEquals(origSticker.id, restoredSticker.id)
        assertEquals("comic_burst", restoredSticker.stickerShapeId)
        assertEquals("neon_glow", restoredSticker.borderFrameStyleId)
        assertEquals("lol", restoredSticker.badgePresetId)
        assertEquals("HA!", restoredSticker.badgeCustomText)
        assertEquals("top_left", restoredSticker.badgePositionId)
        assertEquals("No way bro", restoredSticker.captionText)
        assertEquals("karaoke", restoredSticker.captionAnimationId)
        assertEquals(-12345, restoredSticker.captionColorArgb)
        assertTrue(File(restoredSticker.whatsappWebpPath).exists())
        assertTrue(File(restoredSticker.audioPath!!).exists())
    }

    @Test(expected = IllegalArgumentException::class)
    fun readArchive_rejectsZipWithoutManifest() = runBlocking {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            zip.putNextEntry(ZipEntry("hello.txt"))
            zip.write("not a backup".toByteArray())
            zip.closeEntry()
        }
        backupManager.readArchive(ByteArrayInputStream(out.toByteArray()))
        Unit
    }
}
