package com.example.feature.audio

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.FilterChip
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.core.audio.AudioPreviewPlayer
import com.example.core.audio.AudioRecorderEngine
import com.example.core.audio.AudioProcessor
import com.example.core.audio.PcmBuffer
import com.example.core.audio.RecordingPhase
import com.example.core.audio.VoiceEffectParams
import com.example.core.audio.VoiceEffectPreset
import com.example.core.audio.VoiceEffectProcessor
import com.example.core.common.TimeFormat
import com.example.ui.components.InteractiveWaveformCanvas
import com.example.core.audio.LoudnessStatus
import com.example.core.audio.NormalizationTarget
import com.example.ui.components.MetricBadge
import com.example.ui.components.StudioPrimaryButton
import com.example.ui.theme.MonoTimeStyle
import com.example.ui.theme.StatusSuccess
import com.example.ui.theme.StatusWarning

/**
 * Modal microphone recorder sheet with:
 * - Runtime RECORD_AUDIO permission request
 * - Pause, Resume, Stop, Replay, Delete & Record Again
 * - Hard 10.00-second ceiling & live waveform bars
 * - Automatic microphone release on dismiss/dispose
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun AudioRecorderSheet(
    previewVolume: Float = 1.0f,
    onUseRecording: (PcmBuffer, VoiceEffectParams) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val recorder = remember { AudioRecorderEngine() }
    val player = remember { AudioPreviewPlayer() }
    val recState by recorder.state.collectAsStateWithLifecycle()
    val playState by player.state.collectAsStateWithLifecycle()

    var recordedBuffer by remember { mutableStateOf<PcmBuffer?>(null) }
    var selectedEffect by remember { mutableStateOf(VoiceEffectPreset.NONE) }
    var autoBalance by remember { mutableStateOf(true) }
    var permissionDeniedMsg by remember { mutableStateOf<String?>(null) }

    // Capture buffer automatically if auto-stop hits 10.00s
    LaunchedEffect(recState.phase) {
        if (recState.phase == RecordingPhase.COMPLETED && recordedBuffer == null) {
            recordedBuffer = recorder.consumeLastBuffer()
        }
    }

    // Stop mic & player strictly when user leaves the sheet
    DisposableEffect(Unit) {
        onDispose {
            recorder.cancelAndReset()
            player.stop()
        }
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            permissionDeniedMsg = null
            recordedBuffer = null
            recorder.startRecording(scope, TimeFormat.MAX_AUDIO_DURATION_MS)
        } else {
            permissionDeniedMsg = "Microphone permission is required to record voice stickers. You can still import audio files without it."
        }
    }

    fun startWithPermissionCheck() {
        val hasPerm = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        if (hasPerm) {
            permissionDeniedMsg = null
            recordedBuffer = null
            player.stop()
            recorder.startRecording(scope, TimeFormat.MAX_AUDIO_DURATION_MS)
        } else {
            permissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    ModalBottomSheet(
        onDismissRequest = {
            recorder.cancelAndReset()
            player.stop()
            onDismiss()
        },
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Text(
                text = "Voice Recorder",
                style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.onSurface
            )

            // Live timer
            val displayedMs = recordedBuffer?.durationMs ?: recState.elapsedMs
            Text(
                text = TimeFormat.formatWithLimit(displayedMs),
                style = MonoTimeStyle.copy(fontSize = MaterialTheme.typography.headlineMedium.fontSize),
                color = if (recState.phase == RecordingPhase.RECORDING) {
                    MaterialTheme.colorScheme.secondary
                } else {
                    MaterialTheme.colorScheme.primary
                }
            )

            LinearProgressIndicator(
                progress = { (displayedMs.toFloat() / TimeFormat.MAX_AUDIO_DURATION_MS.toFloat()).coerceIn(0f, 1f) },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .clip(CircleShape),
                color = if (recState.phase == RecordingPhase.RECORDING) {
                    MaterialTheme.colorScheme.secondary
                } else {
                    MaterialTheme.colorScheme.primary
                },
                trackColor = MaterialTheme.colorScheme.surfaceContainerHighest
            )

            val recordedPeaks = remember(recordedBuffer, selectedEffect) {
                val raw = recordedBuffer ?: return@remember null
                val preview = if (selectedEffect == VoiceEffectPreset.NONE) raw else VoiceEffectProcessor.apply(raw, selectedEffect.toParams())
                AudioProcessor.extractWaveformPeaks(preview, 72).toList()
            }
            InteractiveWaveformCanvas(
                peaks = recordedPeaks ?: recState.livePeaks,
                totalDurationMs = recordedBuffer?.durationMs ?: TimeFormat.MAX_AUDIO_DURATION_MS,
                trimStartMs = 0L,
                trimEndMs = recordedBuffer?.durationMs ?: TimeFormat.MAX_AUDIO_DURATION_MS,
                playheadMs = playState.positionMs,
                liveInputLevel = recState.currentLevel,
                peakHoldLevel = recState.peakHoldLevel,
                rmsLevel = recState.rmsLevel,
                isClipping = recState.isClipping,
                isRecording = recState.phase == RecordingPhase.RECORDING || recState.phase == RecordingPhase.PAUSED
            )

            // Quick voice effect audition chips & auto-balance once recorded
            if (recordedBuffer != null) {
                val report = remember(recordedBuffer) {
                    AudioProcessor.analyzeLoudness(recordedBuffer!!, NormalizationTarget.PUNCHY)
                }
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    MetricBadge(
                        label = "${report.status.label} (${report.rmsLabel})",
                        color = when (report.status) {
                            LoudnessStatus.VERY_QUIET, LoudnessStatus.QUIET, LoudnessStatus.CLIPPING -> StatusWarning
                            LoudnessStatus.BALANCED -> StatusSuccess
                            else -> MaterialTheme.colorScheme.primary
                        }
                    )
                    FilterChip(
                        selected = autoBalance,
                        onClick = { autoBalance = !autoBalance; player.stop() },
                        label = { Text(if (autoBalance) "Auto-Balance ON" else "Auto-Balance") },
                        modifier = Modifier.testTag("recorder_auto_balance_chip")
                    )
                }
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    listOf(
                        VoiceEffectPreset.NONE,
                        VoiceEffectPreset.CHIPMUNK,
                        VoiceEffectPreset.DEEP,
                        VoiceEffectPreset.ECHO,
                        VoiceEffectPreset.ROBOT,
                        VoiceEffectPreset.MEGAPHONE
                    ).forEach { preset ->
                        FilterChip(
                            selected = selectedEffect == preset,
                            onClick = {
                                selectedEffect = preset
                                player.stop()
                            },
                            label = { Text(preset.shortLabel) },
                            modifier = Modifier.testTag("recorder_effect_${preset.id}")
                        )
                    }
                }
            }

            val errorText = permissionDeniedMsg ?: recState.errorMessage
            if (!errorText.isNullOrBlank()) {
                Text(
                    text = errorText,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error
                )
            }

            // Transport controls
            Row(
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                when {
                    recordedBuffer != null -> {
                        FilledTonalIconButton(
                            onClick = {
                                player.stop()
                                recordedBuffer = null
                                recorder.cancelAndReset()
                            },
                            modifier = Modifier
                                .size(56.dp)
                                .testTag("recorder_delete_button"),
                            colors = IconButtonDefaults.filledTonalIconButtonColors(
                                containerColor = MaterialTheme.colorScheme.error.copy(alpha = 0.16f),
                                contentColor = MaterialTheme.colorScheme.error
                            )
                        ) {
                            Icon(Icons.Rounded.Delete, contentDescription = "Delete and record again")
                        }

                        FilledTonalIconButton(
                            onClick = {
                                val buf = recordedBuffer ?: return@FilledTonalIconButton
                                if (playState.isPlaying) {
                                    player.stop()
                                } else {
                                    val balanced = if (autoBalance) AudioProcessor.autoNormalize(buf, NormalizationTarget.PUNCHY) else buf
                                    val preview = if (selectedEffect == VoiceEffectPreset.NONE) balanced else VoiceEffectProcessor.apply(balanced, selectedEffect.toParams())
                                    player.play(scope, preview, previewVolume)
                                }
                            },
                            modifier = Modifier
                                .size(68.dp)
                                .testTag("recorder_replay_button"),
                            colors = IconButtonDefaults.filledTonalIconButtonColors(
                                containerColor = MaterialTheme.colorScheme.primary,
                                contentColor = MaterialTheme.colorScheme.onPrimary
                            )
                        ) {
                            Icon(
                                if (playState.isPlaying) Icons.Rounded.Stop else Icons.Rounded.PlayArrow,
                                contentDescription = if (playState.isPlaying) "Stop playback" else "Replay recording",
                                modifier = Modifier.size(32.dp)
                            )
                        }
                    }

                    recState.phase == RecordingPhase.RECORDING -> {
                        FilledTonalIconButton(
                            onClick = { recorder.pauseRecording() },
                            modifier = Modifier
                                .size(56.dp)
                                .testTag("recorder_pause_button")
                        ) {
                            Icon(Icons.Rounded.Pause, contentDescription = "Pause recording")
                        }
                        Box(
                            modifier = Modifier
                                .size(72.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.secondary),
                            contentAlignment = Alignment.Center
                        ) {
                            FilledTonalIconButton(
                                onClick = {
                                    recordedBuffer = recorder.stopAndBuildBuffer()
                                },
                                modifier = Modifier
                                    .size(72.dp)
                                    .testTag("recorder_stop_button"),
                                colors = IconButtonDefaults.filledTonalIconButtonColors(
                                    containerColor = MaterialTheme.colorScheme.secondary,
                                    contentColor = MaterialTheme.colorScheme.onSecondary
                                )
                            ) {
                                Icon(Icons.Rounded.Stop, contentDescription = "Stop recording", modifier = Modifier.size(32.dp))
                            }
                        }
                    }

                    recState.phase == RecordingPhase.PAUSED -> {
                        FilledTonalIconButton(
                            onClick = { recorder.resumeRecording() },
                            modifier = Modifier
                                .size(56.dp)
                                .testTag("recorder_resume_button"),
                            colors = IconButtonDefaults.filledTonalIconButtonColors(
                                containerColor = MaterialTheme.colorScheme.primary,
                                contentColor = MaterialTheme.colorScheme.onPrimary
                            )
                        ) {
                            Icon(Icons.Rounded.Mic, contentDescription = "Resume recording")
                        }
                        FilledTonalIconButton(
                            onClick = {
                                recordedBuffer = recorder.stopAndBuildBuffer()
                            },
                            modifier = Modifier
                                .size(72.dp)
                                .testTag("recorder_stop_button"),
                            colors = IconButtonDefaults.filledTonalIconButtonColors(
                                containerColor = MaterialTheme.colorScheme.secondary,
                                contentColor = MaterialTheme.colorScheme.onSecondary
                            )
                        ) {
                            Icon(Icons.Rounded.Stop, contentDescription = "Stop recording", modifier = Modifier.size(32.dp))
                        }
                    }

                    else -> {
                        FilledTonalIconButton(
                            onClick = { startWithPermissionCheck() },
                            modifier = Modifier
                                .size(76.dp)
                                .testTag("recorder_start_button"),
                            colors = IconButtonDefaults.filledTonalIconButtonColors(
                                containerColor = MaterialTheme.colorScheme.secondary,
                                contentColor = MaterialTheme.colorScheme.onSecondary
                            )
                        ) {
                            Icon(Icons.Rounded.Mic, contentDescription = "Record audio", modifier = Modifier.size(34.dp))
                        }
                    }
                }
            }

            Text(
                text = when {
                    recordedBuffer != null -> "Recording ready • Replay or attach to your sticker"
                    recState.phase == RecordingPhase.RECORDING -> "Recording live • Auto-stops at 00:10.00"
                    recState.phase == RecordingPhase.PAUSED -> "Paused • Tap mic to resume or stop to finish"
                    else -> "Recorded locally on device • Never leaves your phone"
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedButton(
                    onClick = {
                        recorder.cancelAndReset()
                        player.stop()
                        onDismiss()
                    },
                    modifier = Modifier
                        .weight(1f)
                        .height(52.dp)
                ) {
                    Text("Cancel")
                }
                StudioPrimaryButton(
                    label = "Use Audio",
                    icon = Icons.Rounded.Check,
                    enabled = recordedBuffer != null && !recordedBuffer!!.isEmpty,
                    onClick = {
                        val buf = recordedBuffer ?: return@StudioPrimaryButton
                        player.stop()
                        val balanced = if (autoBalance) AudioProcessor.autoNormalize(buf, NormalizationTarget.PUNCHY) else buf
                        onUseRecording(balanced, selectedEffect.toParams())
                    },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("recorder_use_button")
                )
            }
        }
    }
}
