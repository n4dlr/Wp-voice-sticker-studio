package com.example.data.preferences

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.core.audio.ExportAudioFormat
import com.example.core.common.AspectRatioPreset
import com.example.ui.theme.ThemeMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.studioDataStore by preferencesDataStore(name = "studio_settings")

data class StudioSettings(
    val themeMode: ThemeMode = ThemeMode.DARK,
    val defaultAspectRatio: AspectRatioPreset = AspectRatioPreset.SQUARE,
    val exportWebpQuality: Int = 90,
    val preferredAudioFormat: ExportAudioFormat = ExportAudioFormat.OPUS,
    val previewVolume: Float = 1.0f,
    val defaultPublisher: String = "Voice Sticker Studio"
)

class SettingsStore(private val context: Context) {

    private object Keys {
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val DEFAULT_RATIO = stringPreferencesKey("default_ratio")
        val WEBP_QUALITY = intPreferencesKey("webp_quality")
        val AUDIO_FORMAT = stringPreferencesKey("audio_format")
        val PREVIEW_VOLUME = floatPreferencesKey("preview_volume")
        val DEFAULT_PUBLISHER = stringPreferencesKey("default_publisher")
    }

    val settingsFlow: Flow<StudioSettings> = context.studioDataStore.data.map { prefs ->
        StudioSettings(
            themeMode = runCatching { ThemeMode.valueOf(prefs[Keys.THEME_MODE] ?: "DARK") }
                .getOrDefault(ThemeMode.DARK),
            defaultAspectRatio = AspectRatioPreset.fromId(prefs[Keys.DEFAULT_RATIO] ?: "1:1"),
            exportWebpQuality = (prefs[Keys.WEBP_QUALITY] ?: 90).coerceIn(50, 95),
            preferredAudioFormat = ExportAudioFormat.fromExt(prefs[Keys.AUDIO_FORMAT] ?: "opus"),
            previewVolume = (prefs[Keys.PREVIEW_VOLUME] ?: 1.0f).coerceIn(0f, 1f),
            defaultPublisher = prefs[Keys.DEFAULT_PUBLISHER]?.ifBlank { "Voice Sticker Studio" }
                ?: "Voice Sticker Studio"
        )
    }

    suspend fun setThemeMode(mode: ThemeMode) {
        context.studioDataStore.edit { it[Keys.THEME_MODE] = mode.name }
    }

    suspend fun setDefaultAspectRatio(preset: AspectRatioPreset) {
        context.studioDataStore.edit { it[Keys.DEFAULT_RATIO] = preset.id }
    }

    suspend fun setExportWebpQuality(quality: Int) {
        context.studioDataStore.edit { it[Keys.WEBP_QUALITY] = quality.coerceIn(50, 95) }
    }

    suspend fun setPreferredAudioFormat(format: ExportAudioFormat) {
        context.studioDataStore.edit { it[Keys.AUDIO_FORMAT] = format.extension }
    }

    suspend fun setPreviewVolume(volume: Float) {
        context.studioDataStore.edit { it[Keys.PREVIEW_VOLUME] = volume.coerceIn(0f, 1f) }
    }

    suspend fun setDefaultPublisher(publisher: String) {
        context.studioDataStore.edit { it[Keys.DEFAULT_PUBLISHER] = publisher.trim().ifBlank { "Voice Sticker Studio" } }
    }
}
