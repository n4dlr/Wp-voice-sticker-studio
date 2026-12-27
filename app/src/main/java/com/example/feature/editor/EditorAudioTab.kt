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
import androidx.compose.material.icons.rounded.AutoFixHigh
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
import androidx.compose.material3.FilterChip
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
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.rounded.ClosedCaption
import androidx.compose.material3.OutlinedTextField
import androidx.compose.ui.draw.clip
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Equalizer
import androidx.compose.material.icons.rounded.MusicNote
import com.example.core.audio.AudioEditParams
import com.example.core.audio.LoudnessStatus
import com.example.core.audio.NormalizationTarget
import com.example.core.audio.PlaybackState
import com.example.core.audio.SfxPlacement
import com.example.core.audio.SoundEffectType
import com.example.core.audio.TranscriptionState
import com.example.core.audio.TrimHandle
import com.example.core.audio.VoiceEffectPreset
import com.example.core.common.TimeFormat
import com.example.core.image.CaptionAnimationStyle
import com.example.core.image.CaptionPosition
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
    onUpdateAudioParams: ((AudioEditParams) -> AudioEditParams) -> Unit,
    transcriptionState: TranscriptionState = TranscriptionState(),
    onTranscribeClick: () -> Unit = {},
    onDictateClick: () -> Unit = {},
    onStopTranscription: () -> Unit = {},
    onCaptionTextChange: (String) -> Unit = {},
    onCaptionAnimationSelect: (CaptionAnimationStyle) -> Unit = {},
    onCaptionPositionSelect: (CaptionPosition) -> Unit = {},
    onCaptionColorSelect: (Int) -> Unit = {},
    onAutoBalance: (NormalizationTarget) -> Unit = {},
    onPreviewSfx: (SoundEffectType) -> Unit = {},
    onAddSfx: (SoundEffectType, SfxPlacement) -> Unit = { _, _ -> },
    onUpdateSfxGain: (String, Float) -> Unit = { _, _ -> },
    onRemoveSfx: (String) -> Unit = {}
) {
    var showLibraryPicker by remember { mutableStateOf(false) }
    var selectedSfxPlacement by remember { mutableStateOf(SfxPlacement.END) }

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
                        Text("Import MP3/WAV")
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

            // Automated Volume Normalization & Loudness Balancer
            Surface(
                shape = MaterialTheme.shapes.large,
                color = MaterialTheme.colorScheme.surfaceContainer
            ) {
                val report = state.loudnessReport
                val badgeColor = when (report?.status) {
                    LoudnessStatus.VERY_QUIET, LoudnessStatus.QUIET -> StatusWarning
                    LoudnessStatus.CLIPPING -> StatusError
                    LoudnessStatus.BALANCED -> StatusSuccess
                    else -> MaterialTheme.colorScheme.tertiary
                }
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                Icons.Rounded.Equalizer,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp)
                            )
                            Text("Auto Volume Normalization", style = MaterialTheme.typography.titleSmall)
                        }
                        if (report != null) {
                            MetricBadge(label = report.status.label, color = badgeColor)
                        }
                    }

                    if (report != null) {
                        Text(
                            text = "RMS ${report.rmsLabel} • Peak ${report.peakLabel}" +
                                if (report.needsBoost) " • Suggest ${String.format(java.util.Locale.US, "%+.1f dB", report.recommendedGainDb)}" else "",
                            style = MonoBadgeStyle,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        NormalizationTarget.entries.forEach { target ->
                            FilterChip(
                                selected = p.normalizationTarget == target,
                                onClick = {
                                    onUpdateAudioParams { it.copy(normalizationTarget = target, normalize = true) }
                                },
                                label = { Text(target.label) },
                                modifier = Modifier.testTag("editor_norm_target_${target.id}")
                            )
                        }
                    }

                    FilledTonalButton(
                        onClick = { onAutoBalance(p.normalizationTarget) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("editor_auto_balance_button")
                    ) {
                        Icon(Icons.Rounded.AutoFixHigh, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(if (p.normalize) "Re-Balance Quiet Audio" else "Auto-Balance Quiet Recording")
                    }
                }
            }

            // Embedded Funny Sound Effects Library & Mixer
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
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                Icons.Rounded.MusicNote,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.secondary,
                                modifier = Modifier.size(18.dp)
                            )
                            Text("Funny Sound Effects Mixer", style = MaterialTheme.typography.titleSmall)
                        }
                        if (p.soundEffects.isNotEmpty()) {
                            MetricBadge(label = "${p.soundEffects.size} mixed", color = MaterialTheme.colorScheme.secondary)
                        }
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text("Drop at:", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        SfxPlacement.entries.forEach { place ->
                            FilterChip(
                                selected = selectedSfxPlacement == place,
                                onClick = { selectedSfxPlacement = place },
                                label = { Text(place.label) },
                                modifier = Modifier.testTag("sfx_place_${place.name.lowercase()}")
                            )
                        }
                    }

                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        SoundEffectType.entries.forEach { sfx ->
                            Surface(
                                shape = MaterialTheme.shapes.medium,
                                color = MaterialTheme.colorScheme.surfaceContainerHigh
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.padding(start = 10.dp, end = 4.dp, top = 2.dp, bottom = 2.dp)
                                ) {
                                    Text("${sfx.emoji} ${sfx.shortLabel}", style = MaterialTheme.typography.labelLarge)
                                    IconButton(
                                        onClick = { onPreviewSfx(sfx) },
                                        modifier = Modifier.testTag("sfx_preview_${sfx.id}")
                                    ) {
                                        Icon(
                                            Icons.Rounded.PlayArrow,
                                            contentDescription = "Preview ${sfx.label}",
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                    IconButton(
                                        onClick = { onAddSfx(sfx, selectedSfxPlacement) },
                                        modifier = Modifier.testTag("sfx_add_${sfx.id}")
                                    ) {
                                        Icon(
                                            Icons.Rounded.Add,
                                            contentDescription = "Mix ${sfx.label} into voice recording",
                                            tint = MaterialTheme.colorScheme.secondary,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }

                    if (p.soundEffects.isNotEmpty()) {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("Active Mix Overlays", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            p.soundEffects.forEach { mix ->
                                Surface(
                                    shape = MaterialTheme.shapes.small,
                                    color = MaterialTheme.colorScheme.surfaceContainerLowest
                                ) {
                                    Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text(
                                                "${mix.type.emoji} ${mix.type.label} @ ${TimeFormat.formatPrecise(mix.offsetMs)}",
                                                style = MaterialTheme.typography.bodySmall
                                            )
                                            IconButton(onClick = { onRemoveSfx(mix.id) }) {
                                                Icon(
                                                    Icons.Rounded.Delete,
                                                    contentDescription = "Remove ${mix.type.label}",
                                                    tint = MaterialTheme.colorScheme.error,
                                                    modifier = Modifier.size(18.dp)
                                                )
                                            }
                                        }
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            Text("Mix ${(mix.gain * 100).roundToInt()}%", style = MonoBadgeStyle, color = MaterialTheme.colorScheme.secondary)
                                            Slider(
                                                value = mix.gain,
                                                onValueChange = { g -> onUpdateSfxGain(mix.id, g) },
                                                valueRange = 0.15f..1.35f,
                                                modifier = Modifier.weight(1f)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Voice Effect Filters Card (Pitch Shift, Echo, Robot, Megaphone, Hall Reverb)
            Surface(
                shape = MaterialTheme.shapes.large,
                color = MaterialTheme.colorScheme.surfaceContainer
            ) {
                val fx = p.voiceEffect
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                Icons.Rounded.AutoFixHigh,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp)
                            )
                            Text("Voice Effect Filters", style = MaterialTheme.typography.titleSmall)
                        }
                        if (fx.isActive) {
                            MetricBadge(label = fx.preset.shortLabel, color = MaterialTheme.colorScheme.secondary)
                        }
                    }

                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        VoiceEffectPreset.entries.forEach { preset ->
                            FilterChip(
                                selected = fx.preset == preset,
                                onClick = {
                                    onUpdateAudioParams { params ->
                                        val nextFx = if (preset == VoiceEffectPreset.CUSTOM) {
                                            params.voiceEffect.copy(preset = VoiceEffectPreset.CUSTOM)
                                        } else {
                                            preset.toParams()
                                        }
                                        params.copy(voiceEffect = nextFx)
                                    }
                                },
                                label = { Text(preset.shortLabel) },
                                modifier = Modifier.testTag("editor_effect_${preset.id}")
                            )
                        }
                    }

                    Text(
                        text = fx.preset.description,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    // Adjustable DSP sliders
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("Pitch Shift", style = MaterialTheme.typography.bodySmall)
                        val pitchText = if (fx.pitchSemitones > 0f) "+${fx.pitchSemitones.roundToInt()} st" else "${fx.pitchSemitones.roundToInt()} st"
                        Text(pitchText, style = MonoBadgeStyle, color = MaterialTheme.colorScheme.primary)
                    }
                    Slider(
                        value = fx.pitchSemitones,
                        onValueChange = { v ->
                            onUpdateAudioParams {
                                it.copy(voiceEffect = it.voiceEffect.copy(preset = VoiceEffectPreset.CUSTOM, pitchSemitones = v))
                            }
                        },
                        valueRange = -12f..12f
                    )

                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("Echo Mix", style = MaterialTheme.typography.bodySmall)
                        Text("${(fx.echoMix * 100).roundToInt()}%", style = MonoBadgeStyle, color = MaterialTheme.colorScheme.tertiary)
                    }
                    Slider(
                        value = fx.echoMix,
                        onValueChange = { v ->
                            onUpdateAudioParams {
                                it.copy(voiceEffect = it.voiceEffect.copy(preset = VoiceEffectPreset.CUSTOM, echoMix = v))
                            }
                        },
                        valueRange = 0f..0.85f
                    )

                    if (fx.echoMix > 0.02f) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("Echo Delay", style = MaterialTheme.typography.bodySmall)
                            Text("${fx.echoDelayMs} ms", style = MonoBadgeStyle, color = MaterialTheme.colorScheme.tertiary)
                        }
                        Slider(
                            value = fx.echoDelayMs.toFloat(),
                            onValueChange = { v ->
                                onUpdateAudioParams {
                                    it.copy(voiceEffect = it.voiceEffect.copy(preset = VoiceEffectPreset.CUSTOM, echoDelayMs = v.roundToInt()))
                                }
                            },
                            valueRange = 80f..450f
                        )
                    }

                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("Robot Voice", style = MaterialTheme.typography.bodySmall)
                        Text("${(fx.robotMix * 100).roundToInt()}%", style = MonoBadgeStyle, color = MaterialTheme.colorScheme.secondary)
                    }
                    Slider(
                        value = fx.robotMix,
                        onValueChange = { v ->
                            onUpdateAudioParams {
                                it.copy(voiceEffect = it.voiceEffect.copy(preset = VoiceEffectPreset.CUSTOM, robotMix = v))
                            }
                        },
                        valueRange = 0f..1f
                    )

                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("Room Reverb", style = MaterialTheme.typography.bodySmall)
                        Text("${(fx.reverbMix * 100).roundToInt()}%", style = MonoBadgeStyle, color = MaterialTheme.colorScheme.primary)
                    }
                    Slider(
                        value = fx.reverbMix,
                        onValueChange = { v ->
                            onUpdateAudioParams {
                                it.copy(voiceEffect = it.voiceEffect.copy(preset = VoiceEffectPreset.CUSTOM, reverbMix = v))
                            }
                        },
                        valueRange = 0f..0.85f
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text("Megaphone / Radio Grit", style = MaterialTheme.typography.bodyMedium)
                            Text("Bandpass 440 Hz – 3 kHz with warm overdrive", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Switch(
                            checked = fx.megaphone,
                            onCheckedChange = { on ->
                                onUpdateAudioParams {
                                    it.copy(voiceEffect = it.voiceEffect.copy(preset = VoiceEffectPreset.CUSTOM, megaphone = on))
                                }
                            }
                        )
                    }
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

            // Auto-Captions & Speech-to-Text Overlay Card
            Surface(
                shape = MaterialTheme.shapes.large,
                color = MaterialTheme.colorScheme.surfaceContainer
            ) {
                val t = state.transform
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                Icons.Rounded.ClosedCaption,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp)
                            )
                            Text("Auto Captions & Transcript", style = MaterialTheme.typography.titleSmall)
                        }
                        if (t.captionText.isNotBlank() && t.captionAnimation != CaptionAnimationStyle.NONE) {
                            MetricBadge(label = t.captionAnimation.label, color = MaterialTheme.colorScheme.secondary)
                        }
                    }

                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (transcriptionState.isListening) {
                            FilledTonalButton(
                                onClick = onStopTranscription,
                                modifier = Modifier.testTag("editor_stop_stt_button")
                            ) {
                                Icon(Icons.Rounded.Stop, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Stop Listening")
                            }
                        } else {
                            FilledTonalButton(
                                onClick = onTranscribeClick,
                                modifier = Modifier.testTag("editor_transcribe_audio_button")
                            ) {
                                Icon(Icons.Rounded.ClosedCaption, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Transcribe Audio")
                            }
                            OutlinedButton(
                                onClick = onDictateClick,
                                modifier = Modifier.testTag("editor_dictate_caption_button")
                            ) {
                                Icon(Icons.Rounded.Mic, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Dictate")
                            }
                        }
                    }

                    if (!transcriptionState.statusNote.isNullOrBlank()) {
                        Text(
                            text = transcriptionState.statusNote +
                                if (transcriptionState.partialText.isNotBlank()) " \"${transcriptionState.partialText}\"" else "",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    } else if (!transcriptionState.errorMessage.isNullOrBlank()) {
                        Text(
                            text = transcriptionState.errorMessage,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }

                    OutlinedTextField(
                        value = t.captionText,
                        onValueChange = { onCaptionTextChange(it.take(120)) },
                        label = { Text("Sticker Caption Overlay") },
                        placeholder = { Text("Auto-transcribed or custom reaction line") },
                        maxLines = 2,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("editor_caption_input")
                    )

                    Text("Animation Style", style = MaterialTheme.typography.bodySmall)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        CaptionAnimationStyle.entries.forEach { style ->
                            FilterChip(
                                selected = t.captionAnimation == style,
                                onClick = { onCaptionAnimationSelect(style) },
                                label = { Text(style.label) },
                                modifier = Modifier.testTag("editor_caption_anim_${style.id}")
                            )
                        }
                    }

                    Text("Position", style = MaterialTheme.typography.bodySmall)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        CaptionPosition.entries.forEach { pos ->
                            FilterChip(
                                selected = t.captionPosition == pos,
                                onClick = { onCaptionPositionSelect(pos) },
                                label = { Text(pos.label) }
                            )
                        }
                    }

                    val captionColors = listOf(
                        android.graphics.Color.WHITE,
                        android.graphics.Color.parseColor("#FFD166"),
                        android.graphics.Color.parseColor("#10D9A0"),
                        android.graphics.Color.parseColor("#FF6B4A"),
                        android.graphics.Color.parseColor("#8B7CFF")
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        captionColors.forEach { argb ->
                            val selected = t.captionColorArgb == argb
                            androidx.compose.foundation.layout.Box(
                                modifier = Modifier
                                    .size(48.dp)
                                    .clip(androidx.compose.foundation.shape.RoundedCornerShape(12.dp))
                                    .clickable { onCaptionColorSelect(argb) }
                                    .padding(8.dp)
                                    .clip(CircleShape)
                                    .background(androidx.compose.ui.graphics.Color(argb))
                                    .border(
                                        width = if (selected) 3.dp else 1.dp,
                                        color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                                        shape = CircleShape
                                    )
                            )
                        }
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
