package com.example.core.audio

import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import java.util.Locale

data class TranscriptionState(
    val isListening: Boolean = false,
    val isFileMode: Boolean = false,
    val partialText: String = "",
    val finalText: String = "",
    val statusNote: String? = null,
    val errorMessage: String? = null
)

/**
 * On-device speech-to-text helper powered by Android SpeechRecognizer.
 * Prefers offline recognition when installed; supports API 33+ direct audio-file
 * transcription and falls back to live microphone dictation on older Android versions.
 */
class SpeechTranscriber(private val context: Context) {

    private val mainHandler = Handler(Looper.getMainLooper())
    private var recognizer: SpeechRecognizer? = null
    private var activePfd: ParcelFileDescriptor? = null

    private val _state = MutableStateFlow(TranscriptionState())
    val state: StateFlow<TranscriptionState> = _state.asStateFlow()

    fun isAvailable(): Boolean = SpeechRecognizer.isRecognitionAvailable(context)

    fun startMicrophoneTranscription(
        languageTag: String = Locale.getDefault().toLanguageTag(),
        onResult: (String) -> Unit
    ) {
        if (!isAvailable()) {
            _state.value = TranscriptionState(
                errorMessage = "Speech recognition service is not available on this device. You can type a caption manually."
            )
            return
        }
        mainHandler.post {
            stopInternal()
            val intent = buildBaseIntent(languageTag)
            val sr = SpeechRecognizer.createSpeechRecognizer(context)
            recognizer = sr
            sr.setRecognitionListener(makeListener(onResult, isFileMode = false))
            _state.value = TranscriptionState(
                isListening = true,
                isFileMode = false,
                statusNote = "Listening… speak the caption clearly"
            )
            runCatching { sr.startListening(intent) }.onFailure { err ->
                stopInternal()
                _state.value = TranscriptionState(
                    errorMessage = err.message ?: "Could not start speech recognition."
                )
            }
        }
    }

    /**
     * Transcribes an encoded PCM/WAV file on Android 13+ (API 33+) via EXTRA_AUDIO_SOURCE.
     * Returns false if the device doesn't support file-based transcription so callers can prompt mic dictation.
     */
    fun transcribeWavFileIfSupported(
        wavFile: File,
        sampleRate: Int,
        languageTag: String = Locale.getDefault().toLanguageTag(),
        onResult: (String) -> Unit,
        onUnsupported: () -> Unit
    ) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU || !isAvailable() || !wavFile.exists()) {
            onUnsupported()
            return
        }
        mainHandler.post {
            stopInternal()
            val pfd = runCatching {
                ParcelFileDescriptor.open(wavFile, ParcelFileDescriptor.MODE_READ_ONLY)
            }.getOrNull()
            if (pfd == null) {
                onUnsupported()
                return@post
            }
            activePfd = pfd
            val intent = buildBaseIntent(languageTag).apply {
                putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE, pfd)
                putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_CHANNEL_COUNT, 1)
                putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_ENCODING, android.media.AudioFormat.ENCODING_PCM_16BIT)
                putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_SAMPLING_RATE, sampleRate)
            }
            val sr = runCatching {
                SpeechRecognizer.createOnDeviceSpeechRecognizer(context)
            }.getOrElse {
                SpeechRecognizer.createSpeechRecognizer(context)
            }
            recognizer = sr
            sr.setRecognitionListener(
                makeListener(
                    onResult = onResult,
                    isFileMode = true,
                    onFallbackNeeded = onUnsupported
                )
            )
            _state.value = TranscriptionState(
                isListening = true,
                isFileMode = true,
                statusNote = "Transcribing audio clip locally…"
            )
            runCatching { sr.startListening(intent) }.onFailure {
                stopInternal()
                onUnsupported()
            }
        }
    }

    fun stop() {
        mainHandler.post {
            stopInternal()
            _state.value = _state.value.copy(isListening = false, statusNote = null)
        }
    }

    fun release() {
        mainHandler.post { stopInternal() }
    }

    private fun stopInternal() {
        runCatching { recognizer?.stopListening() }
        runCatching { recognizer?.cancel() }
        runCatching { recognizer?.destroy() }
        recognizer = null
        runCatching { activePfd?.close() }
        activePfd = null
    }

    private fun buildBaseIntent(languageTag: String): Intent =
        Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, languageTag)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
            putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
        }

    private fun makeListener(
        onResult: (String) -> Unit,
        isFileMode: Boolean,
        onFallbackNeeded: (() -> Unit)? = null
    ): RecognitionListener = object : RecognitionListener {
        override fun onReadyForSpeech(params: Bundle?) {
            _state.value = _state.value.copy(
                isListening = true,
                statusNote = if (isFileMode) "Transcribing audio clip…" else "Listening… speak now"
            )
        }

        override fun onBeginningOfSpeech() {}
        override fun onRmsChanged(rmsdB: Float) {}
        override fun onBufferReceived(buffer: ByteArray?) {}

        override fun onEndOfSpeech() {
            _state.value = _state.value.copy(statusNote = "Finalizing caption…")
        }

        override fun onPartialResults(partialResults: Bundle?) {
            val text = partialResults
                ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                ?.firstOrNull()
                .orEmpty()
                .trim()
            if (text.isNotEmpty()) {
                _state.value = _state.value.copy(partialText = text)
            }
        }

        override fun onResults(results: Bundle?) {
            val text = results
                ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                ?.firstOrNull()
                .orEmpty()
                .trim()
            stopInternal()
            if (text.isNotEmpty()) {
                _state.value = TranscriptionState(
                    finalText = text,
                    statusNote = "Caption generated!"
                )
                onResult(text)
            } else if (isFileMode && onFallbackNeeded != null) {
                onFallbackNeeded()
            } else {
                _state.value = TranscriptionState(errorMessage = "No clear speech detected. Try again or type manually.")
            }
        }

        override fun onError(error: Int) {
            stopInternal()
            if (isFileMode && onFallbackNeeded != null &&
                error in listOf(
                    SpeechRecognizer.ERROR_CLIENT,
                    SpeechRecognizer.ERROR_AUDIO,
                    SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS,
                    SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE,
                    SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED
                )
            ) {
                onFallbackNeeded()
                return
            }
            val msg = when (error) {
                SpeechRecognizer.ERROR_NO_MATCH -> "No speech recognized. Speak closer or type your caption."
                SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "Listening timed out. Tap Transcribe to try again."
                SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT ->
                    "Offline speech pack unavailable. Download it in system settings or type manually."
                SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS ->
                    "Microphone permission is required for dictation."
                SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "Speech engine is busy. Wait a moment and retry."
                else -> "Could not transcribe audio (code $error). You can type the caption manually."
            }
            _state.value = TranscriptionState(errorMessage = msg)
        }

        override fun onEvent(eventType: Int, params: Bundle?) {}
    }
}
