package com.example.feature.editor

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AudioFile
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.core.audio.AudioEditParams
import com.example.core.audio.PlaybackState
import com.example.core.audio.TrimHandle
import com.example.core.common.TimeFormat
import com.example.domain.model.AudioClip
import com.example.ui.components.InteractiveWaveformCanvas
import com.example.ui.components.MetricBadge
import com.example.ui.components.StudioPrimaryButton
import com.example.ui.theme.MonoBadgeStyle
import com.example.ui.theme.MonoTimeStyle
import com.example.ui.theme.StatusError
import com.example.ui.theme.StatusSuccess
import com.example.ui.theme.StatusWarning
import kotlin.math.roundToInt

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun EditorAudioTab(
    state: EditorUiState,
    playState: PlaybackState,
    savedClips: List<AudioClip>,
    onOpenRecorder: () -> Unit,
    onImportAudio: () -> Unit,
    onSelectSavedClip: (String) -> Unit,
    onRemoveAudio: () -> Unit,
    onTogglePreview: () -> Unit,
    onClampToTenSeconds: () -> Unit,
    onToggleAutoClamp: (Boolean) -> Unit,
    onTrimChanged: (Long, Long, TrimHandle) -> Unit,
    onQuickTrimDuration: (Long) -> Unit,
    onNudgeTrim: (deltaStartMs: Long, deltaEndMs: Long) -> Unit,
    onUpdateAudioParams: ((AudioEditParams) -> AudioEditParams) -> Unit
) {
    var showLibraryPicker by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Audio Sources
        Surface(
            shape = MaterialTheme.shapes.large,
            color = MaterialTheme.colorScheme.surfaceContainer
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text("Audio Source (Max 10.00s)", style = MaterialTheme.typography.titleSmall)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilledTonalButton(
                        onClick = onOpenRecorder,
                        modifier = Modifier.testTag("editor_record_audio")
                    ) {
                        Icon(Icons.Rounded.Mic, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Record")
                    }
                    OutlinedButton(
                        onClick = onImportAudio,
                        modifier = Modifier.testTag("editor_import_audio")
                    ) {
                        Icon(Icons.Rounded.AudioFile, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Import")
                    }
                    if (savedClips.isNotEmpty()) {
                        OutlinedButton(onClick = { showLibraryPicker = true }) {
                            Icon(Icons.Rounded.LibraryMusic, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Library")
                        }
                    }
                }
            }
        }

        val buffer = state.rawAudioBuffer
        if (buffer == null) {
            Surface(
                shape = MaterialTheme.shapes.large,
                color = MaterialTheme.colorScheme.surfaceContainer
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text("No audio attached yet", style = MaterialTheme.typography.titleSmall)
                    Text(
                        "Record your voice or import MP3, WAV, AAC, M4A, OGG, FLAC, or MP4 audio to create a real WhatsApp Sound Sticker.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        } else {
            val p = state.audioParams
            val isClampedAtLimit = state.trimAlertMessage?.contains("Auto-clamped", ignoreCase = true) == true
            // Interactive Real-Time Waveform & 10s Validator Studio
            Surface(
                shape = MaterialTheme.shapes.large,
                color = MaterialTheme.colorScheme.surfaceContainer
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                text = state.audioLabel ?: "Voice Audio",
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = TimeFormat.formatWithLimit(state.selectedAudioDurationMs),
                                    style = MonoTimeStyle,
                                    color = if (state.isAudioExceedingLimit) StatusError else StatusSuccess
                                )
                                MetricBadge(
                                    label = "Peak ${state.peakDbfsLabel}",
                                    color = MaterialTheme.colorScheme.tertiary
                                )
                            }
                        }
                        IconButton(onClick = onRemoveAudio) {
                            Icon(
                                Icons.Rounded.Delete,
                                contentDescription = "Remove audio",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    // Robust 10s Validator Status & Auto-Clamp Alert
                    AnimatedVisibility(
                        visible = state.isAudioExceedingLimit || !state.trimAlertMessage.isNullOrBlank(),
                        enter = fadeIn(),
                        exit = fadeOut()
                    ) {
                        val alertColor = if (state.isAudioExceedingLimit) StatusError else StatusWarning
                        Surface(
                            shape = MaterialTheme.shapes.small,
                            color = alertColor.copy(alpha = 0.14f),
                            modifier = Modifier.testTag("audio_trim_alert_banner")
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.WarningAmber,
                                        contentDescription = "Trim validation alert",
                                        tint = alertColor,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Text(
                                        text = state.trimAlertMessage
                                            ?: "Selection exceeds 00:10.00 WhatsApp limit.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = alertColor
                                    )
                                }
                                if (state.isAudioExceedingLimit) {
                                    TextButton(
                                        onClick = onClampToTenSeconds,
                                        modifier = Modifier.testTag("audio_fit_10s_button")
                                    ) {
                                        Text("Clamp 10s")
                                    }
                                }
                            }
                        }
                    }

                    if (!state.isAudioExceedingLimit && !isClampedAtLimit) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.CheckCircle,
                                contentDescription = "Valid duration",
                                tint = StatusSuccess,
                                modifier = Modifier.size(14.dp)
                            )
                            Text(
                                text = "WhatsApp duration valid (≤ 00:10.00)",
                                style = MaterialTheme.typography.bodySmall,
                                color = StatusSuccess
                            )
                        }
                    }

                    // Real-time mirrored waveform canvas with time ruler & 10s bracket
                    InteractiveWaveformCanvas(
                        peaks = state.waveformPeaks,
                        totalDurationMs = buffer.durationMs,
                        trimStartMs = p.trimStartMs,
                        trimEndMs = p.trimEndMs,
                        playheadMs = playState.positionMs,
                        fadeInMs = p.fadeInMs,
                        fadeOutMs = p.fadeOutMs,
                        showRuler = true,
                        onTrimChanged = onTrimChanged
                    )

                    // Precision start/end nudge controls & quick duration presets
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            "Start ${TimeFormat.formatPrecise(p.trimStartMs)}",
                            style = MonoBadgeStyle,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            "End ${TimeFormat.formatPrecise(p.trimEndMs)}",
                            style = MonoBadgeStyle,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        AssistChip(onClick = { onNudgeTrim(-100L, 0L) }, label = { Text("In -0.1s") })
                        AssistChip(onClick = { onNudgeTrim(+100L, 0L) }, label = { Text("In +0.1s") })
                        AssistChip(onClick = { onNudgeTrim(0L, -100L) }, label = { Text("Out -0.1s") })
                        AssistChip(onClick = { onNudgeTrim(0L, +100L) }, label = { Text("Out +0.1s") })
                        AssistChip(onClick = { onQuickTrimDuration(3_000L) }, label = { Text("3s") })
                        AssistChip(onClick = { onQuickTrimDuration(5_000L) }, label = { Text("5s") })
                        AssistChip(onClick = { onQuickTrimDuration(10_000L) }, label = { Text("10s Max") })
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text("Auto-Clamp to 10s Limit", style = MaterialTheme.typography.bodyMedium)
                            Text(
                                "Automatically cap drag handles at 00:10.00 for WhatsApp compatibility",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = state.autoClampTo10s,
                            onCheckedChange = onToggleAutoClamp,
                            modifier = Modifier.testTag("audio_auto_clamp_switch")
                        )
                    }

                    StudioPrimaryButton(
                        label = if (playState.isPlaying) "Stop Preview" else "Play Trimmed Segment",
                        icon = if (playState.isPlaying) Icons.Rounded.Stop else Icons.Rounded.PlayArrow,
                        onClick = onTogglePreview,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("editor_play_audio_preview")
                    )
                }
            }

            // DSP Controls: Volume, Fade-In, Fade-Out, Normalize, Remove Silence
            Surface(
                shape = MaterialTheme.shapes.large,
                color = MaterialTheme.colorScheme.surfaceContainer
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text("Studio Shaping", style = MaterialTheme.typography.titleSmall)

                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("Volume Boost", style = MaterialTheme.typography.bodySmall)
                        Text("${(p.volume * 100).roundToInt()}%", style = MonoBadgeStyle, color = MaterialTheme.colorScheme.primary)
                    }
                    Slider(
                        value = p.volume,
                        onValueChange = { v -> onUpdateAudioParams { it.copy(volume = v) } },
                        valueRange = 0.1f..2.0f
                    )

                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("Fade In", style = MaterialTheme.typography.bodySmall)
                        Text("${p.fadeInMs} ms", style = MonoBadgeStyle, color = MaterialTheme.colorScheme.tertiary)
                    }
                    Slider(
                        value = p.fadeInMs.toFloat(),
                        onValueChange = { v -> onUpdateAudioParams { it.copy(fadeInMs = v.toLong()) } },
                        valueRange = 0f..1500f
                    )

                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("Fade Out", style = MaterialTheme.typography.bodySmall)
                        Text("${p.fadeOutMs} ms", style = MonoBadgeStyle, color = MaterialTheme.colorScheme.tertiary)
                    }
                    Slider(
                        value = p.fadeOutMs.toFloat(),
                        onValueChange = { v -> onUpdateAudioParams { it.copy(fadeOutMs = v.toLong()) } },
                        valueRange = 0f..1500f
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text("Normalize Volume", style = MaterialTheme.typography.bodyMedium)
                            Text("Raise quiet clips cleanly to studio peak", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Switch(
                            checked = p.normalize,
                            onCheckedChange = { c -> onUpdateAudioParams { it.copy(normalize = c) } }
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text("Remove Leading/Trailing Silence", style = MaterialTheme.typography.bodyMedium)
                            Text("Auto-tighten silent edges with 40ms cushion", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Switch(
                            checked = p.removeSilence,
                            onCheckedChange = { c -> onUpdateAudioParams { it.copy(removeSilence = c) } }
                        )
                    }
                }
            }
        }
    }

    if (showLibraryPicker) {
        AlertDialog(
            onDismissRequest = { showLibraryPicker = false },
            title = { Text("Pick from Audio Library") },
            text = {
                LazyColumn(modifier = Modifier.height(260.dp)) {
                    items(savedClips, key = { it.id }) { clip ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    onSelectSavedClip(clip.id)
                                    showLibraryPicker = false
                                }
                                .padding(vertical = 12.dp, horizontal = 8.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(clip.name, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                            Text(TimeFormat.formatPrecise(clip.durationMs), style = MonoBadgeStyle, color = MaterialTheme.colorScheme.primary)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showLibraryPicker = false }) { Text("Close") }
            }
        )
    }
}
