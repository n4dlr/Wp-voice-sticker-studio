package com.example.data.database

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import com.example.domain.model.AudioClip
import com.example.domain.model.ExportStatus
import com.example.domain.model.Sticker
import com.example.domain.model.StickerPack
import com.example.domain.model.StickerTags

@Entity(tableName = "stickers")
data class StickerEntity(
    @PrimaryKey val id: String,
    val name: String,
    val emojisCsv: String,
    val sourceImagePath: String,
    val previewPath: String,
    val whatsappWebpPath: String,
    val audioClipId: String?,
    val audioPath: String?,
    val audioDurationMs: Long,
    val audioFormatExt: String?,
    val aspectRatioId: String,
    val customWidth: Int,
    val customHeight: Int,
    val fitModeId: String,
    val scale: Float,
    val offsetX: Float,
    val offsetY: Float,
    val rotationDegrees: Float,
    val flipHorizontal: Boolean,
    val flipVertical: Boolean,
    val transparentCanvas: Boolean,
    val backgroundColorArgb: Int,
    val removeBackground: Boolean,
    val bgTolerance: Float,
    val borderWidthPx: Int,
    val borderColorArgb: Int,
    val cropToSquareOnExport: Boolean,
    val isAnimated: Boolean,
    val exportStatus: String,
    val createdAt: Long,
    val updatedAt: Long,
    val stickerShapeId: String = "none",
    val borderFrameStyleId: String = "solid",
    val badgePresetId: String = "none",
    val badgeCustomText: String = "",
    val badgePositionId: String = "top_right",
    val captionText: String = "",
    val captionAnimationId: String = "none",
    val captionPositionId: String = "bottom",
    val captionColorArgb: Int = -1,
    val isFavorite: Boolean = false,
    val tagsCsv: String = ""
) {
    fun toDomain(): Sticker = Sticker(
        id = id,
        name = name,
        emojis = emojisCsv.split(",").map { it.trim() }.filter { it.isNotEmpty() },
        sourceImagePath = sourceImagePath,
        previewPath = previewPath,
        whatsappWebpPath = whatsappWebpPath,
        audioClipId = audioClipId,
        audioPath = audioPath,
        audioDurationMs = audioDurationMs,
        audioFormatExt = audioFormatExt,
        aspectRatioId = aspectRatioId,
        customWidth = customWidth,
        customHeight = customHeight,
        fitModeId = fitModeId,
        scale = scale,
        offsetX = offsetX,
        offsetY = offsetY,
        rotationDegrees = rotationDegrees,
        flipHorizontal = flipHorizontal,
        flipVertical = flipVertical,
        transparentCanvas = transparentCanvas,
        backgroundColorArgb = backgroundColorArgb,
        removeBackground = removeBackground,
        bgTolerance = bgTolerance,
        borderWidthPx = borderWidthPx,
        borderColorArgb = borderColorArgb,
        cropToSquareOnExport = cropToSquareOnExport,
        isAnimated = isAnimated,
        exportStatus = runCatching { ExportStatus.valueOf(exportStatus) }.getOrDefault(ExportStatus.DRAFT),
        createdAt = createdAt,
        updatedAt = updatedAt,
        stickerShapeId = stickerShapeId,
        borderFrameStyleId = borderFrameStyleId,
        badgePresetId = badgePresetId,
        badgeCustomText = badgeCustomText,
        badgePositionId = badgePositionId,
        captionText = captionText,
        captionAnimationId = captionAnimationId,
        captionPositionId = captionPositionId,
        captionColorArgb = captionColorArgb,
        isFavorite = isFavorite,
        tags = StickerTags.parseCsv(tagsCsv)
    )

    companion object {
        fun fromDomain(s: Sticker): StickerEntity = StickerEntity(
            id = s.id,
            name = s.name,
            emojisCsv = s.emojis.joinToString(","),
            sourceImagePath = s.sourceImagePath,
            previewPath = s.previewPath,
            whatsappWebpPath = s.whatsappWebpPath,
            audioClipId = s.audioClipId,
            audioPath = s.audioPath,
            audioDurationMs = s.audioDurationMs,
            audioFormatExt = s.audioFormatExt,
            aspectRatioId = s.aspectRatioId,
            customWidth = s.customWidth,
            customHeight = s.customHeight,
            fitModeId = s.fitModeId,
            scale = s.scale,
            offsetX = s.offsetX,
            offsetY = s.offsetY,
            rotationDegrees = s.rotationDegrees,
            flipHorizontal = s.flipHorizontal,
            flipVertical = s.flipVertical,
            transparentCanvas = s.transparentCanvas,
            backgroundColorArgb = s.backgroundColorArgb,
            removeBackground = s.removeBackground,
            bgTolerance = s.bgTolerance,
            borderWidthPx = s.borderWidthPx,
            borderColorArgb = s.borderColorArgb,
            cropToSquareOnExport = s.cropToSquareOnExport,
            isAnimated = s.isAnimated,
            exportStatus = s.exportStatus.name,
            createdAt = s.createdAt,
            updatedAt = s.updatedAt,
            stickerShapeId = s.stickerShapeId,
            borderFrameStyleId = s.borderFrameStyleId,
            badgePresetId = s.badgePresetId,
            badgeCustomText = s.badgeCustomText,
            badgePositionId = s.badgePositionId,
            captionText = s.captionText,
            captionAnimationId = s.captionAnimationId,
            captionPositionId = s.captionPositionId,
            captionColorArgb = s.captionColorArgb,
            isFavorite = s.isFavorite,
            tagsCsv = StickerTags.toCsv(s.tags)
        )
    }
}

@Entity(tableName = "sticker_packs")
data class StickerPackEntity(
    @PrimaryKey val id: String,
    val name: String,
    val publisher: String,
    val trayIconPath: String?,
    val isAnimated: Boolean,
    val imageDataVersion: Int,
    val exportStatus: String,
    val createdAt: Long,
    val updatedAt: Long
) {
    fun toDomain(stickerCount: Int = 0, stickers: List<Sticker> = emptyList()): StickerPack = StickerPack(
        id = id,
        name = name,
        publisher = publisher,
        trayIconPath = trayIconPath,
        isAnimated = isAnimated,
        imageDataVersion = imageDataVersion,
        exportStatus = runCatching { ExportStatus.valueOf(exportStatus) }.getOrDefault(ExportStatus.DRAFT),
        createdAt = createdAt,
        updatedAt = updatedAt,
        stickerCount = stickerCount,
        stickers = stickers
    )
}

@Entity(
    tableName = "pack_sticker_cross_ref",
    primaryKeys = ["packId", "stickerId"],
    foreignKeys = [
        ForeignKey(
            entity = StickerPackEntity::class,
            parentColumns = ["id"],
            childColumns = ["packId"],
            onDelete = ForeignKey.CASCADE
        ),
        ForeignKey(
            entity = StickerEntity::class,
            parentColumns = ["id"],
            childColumns = ["stickerId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("packId"), Index("stickerId")]
)
data class PackStickerCrossRef(
    val packId: String,
    val stickerId: String,
    val sortOrder: Int
)

@Entity(tableName = "audio_clips")
data class AudioClipEntity(
    @PrimaryKey val id: String,
    val name: String,
    val filePath: String,
    val durationMs: Long,
    val sampleRate: Int,
    val sizeBytes: Long,
    val sourceType: String,
    val trimStartMs: Long,
    val trimEndMs: Long,
    val volume: Float,
    val fadeInMs: Long,
    val fadeOutMs: Long,
    val normalize: Boolean,
    val removeSilence: Boolean,
    val waveformPeaksCsv: String,
    val createdAt: Long
) {
    fun toDomain(): AudioClip = AudioClip(
        id = id,
        name = name,
        filePath = filePath,
        durationMs = durationMs,
        sampleRate = sampleRate,
        sizeBytes = sizeBytes,
        sourceType = sourceType,
        trimStartMs = trimStartMs,
        trimEndMs = trimEndMs,
        volume = volume,
        fadeInMs = fadeInMs,
        fadeOutMs = fadeOutMs,
        normalize = normalize,
        removeSilence = removeSilence,
        waveformPeaksCsv = waveformPeaksCsv,
        createdAt = createdAt
    )

    companion object {
        fun fromDomain(c: AudioClip): AudioClipEntity = AudioClipEntity(
            id = c.id,
            name = c.name,
            filePath = c.filePath,
            durationMs = c.durationMs,
            sampleRate = c.sampleRate,
            sizeBytes = c.sizeBytes,
            sourceType = c.sourceType,
            trimStartMs = c.trimStartMs,
            trimEndMs = c.trimEndMs,
            volume = c.volume,
            fadeInMs = c.fadeInMs,
            fadeOutMs = c.fadeOutMs,
            normalize = c.normalize,
            removeSilence = c.removeSilence,
            waveformPeaksCsv = c.waveformPeaksCsv,
            createdAt = c.createdAt
        )
    }
}
