package com.example.domain.model

import com.example.core.common.AspectRatioPreset
import com.example.core.common.FitMode

enum class ExportStatus(val label: String) {
    DRAFT("Draft"),
    READY("Ready"),
    INVALID("Needs Fix"),
    EXPORTED("Added to WhatsApp"),
    CANCELLED("Cancelled")
}

data class Sticker(
    val id: String,
    val name: String,
    val emojis: List<String>,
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
    val exportStatus: ExportStatus,
    val createdAt: Long,
    val updatedAt: Long
) {
    val hasAudio: Boolean get() = !audioPath.isNullOrBlank() && audioDurationMs > 0L
    val aspectPreset: AspectRatioPreset get() = AspectRatioPreset.fromId(aspectRatioId)
    val fitMode: FitMode get() = FitMode.fromId(fitModeId)
    val aspectLabel: String
        get() = if (aspectPreset == AspectRatioPreset.CUSTOM) "${customWidth}×${customHeight}" else aspectPreset.label
}

data class StickerPack(
    val id: String,
    val name: String,
    val publisher: String,
    val trayIconPath: String?,
    val isAnimated: Boolean,
    val imageDataVersion: Int,
    val exportStatus: ExportStatus,
    val createdAt: Long,
    val updatedAt: Long,
    val stickerCount: Int = 0,
    val stickers: List<Sticker> = emptyList()
)

data class AudioClip(
    val id: String,
    val name: String,
    val filePath: String,
    val durationMs: Long,
    val sampleRate: Int,
    val sizeBytes: Long,
    val sourceType: String, // "RECORDED", "IMPORTED", "VIDEO_EXTRACT"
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
    val effectiveDurationMs: Long get() = (trimEndMs - trimStartMs).coerceAtLeast(0L)
    val waveformPeaks: List<Float>
        get() = if (waveformPeaksCsv.isBlank()) {
            emptyList()
        } else {
            waveformPeaksCsv.split(",").mapNotNull { it.toFloatOrNull() }
        }
}
