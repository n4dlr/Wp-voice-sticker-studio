package com.example.di

import android.content.Context
import com.example.core.audio.AudioDecoder
import com.example.core.audio.SpeechTranscriber
import com.example.core.storage.MediaStorageManager
import com.example.core.storage.PackBackupManager
import com.example.core.whatsapp.WhatsAppExportManager
import com.example.data.database.AppDatabase
import com.example.data.preferences.SettingsStore
import com.example.data.repository.AudioRepository
import com.example.data.repository.PackRepository
import com.example.data.repository.StickerRepository

/**
 * Manual constructor-injection container keeping architecture clean, modular,
 * and testable without unnecessary annotation-processing overhead.
 */
class AppContainer(context: Context) {
    private val appContext = context.applicationContext

    val storageManager = MediaStorageManager(appContext)
    val audioDecoder = AudioDecoder(appContext)
    val database = AppDatabase.getInstance(appContext)
    val settingsStore = SettingsStore(appContext)

    val stickerRepository = StickerRepository(
        stickerDao = database.stickerDao(),
        packDao = database.stickerPackDao(),
        storage = storageManager,
        audioClipDao = database.audioClipDao()
    )
    val packRepository = PackRepository(
        packDao = database.stickerPackDao(),
        stickerDao = database.stickerDao()
    )
    val audioRepository = AudioRepository(
        audioClipDao = database.audioClipDao(),
        storage = storageManager,
        stickerDao = database.stickerDao()
    )
    val exportManager = WhatsAppExportManager(
        context = appContext,
        storage = storageManager,
        audioDecoder = audioDecoder
    )
    val packBackupManager = PackBackupManager(
        context = appContext,
        storage = storageManager,
        packRepository = packRepository,
        stickerRepository = stickerRepository,
        audioRepository = audioRepository
    )
    val speechTranscriber = SpeechTranscriber(appContext)
}
