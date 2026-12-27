package com.example.feature.editor

import android.graphics.Color
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AspectRatio
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.Flip
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.RotateRight
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.core.common.AspectRatioPreset
import com.example.core.image.BadgePosition
import com.example.core.image.BadgePresetStyle
import com.example.core.image.BorderFrameStyle
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.LocalOffer
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.example.core.image.StickerShape
import com.example.domain.model.StickerTags
import com.example.ui.components.InteractiveAspectRatioGrid
import com.example.ui.theme.MonoBadgeStyle
import kotlin.math.roundToInt

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun EditorVisualTab(
    state: EditorUiState,
    onPickGallery: () -> Unit,
    onPickFile: () -> Unit,
    onCaptureCamera: () -> Unit,
    onOpenAspectSheet: () -> Unit,
    onSelectAspectPreset: (AspectRatioPreset) -> Unit,
    onCustomDimensionsChange: (Int, Int) -> Unit,
    onNameChange: (String) -> Unit,
    onEmojiChange: (String) -> Unit,
    onRotate90: () -> Unit,
    onFlipH: () -> Unit,
    onFlipV: () -> Unit,
    onScaleChange: (Float) -> Unit,
    onTransparentToggle: (Boolean) -> Unit,
    onBgColorSelect: (Int) -> Unit,
    onRemoveBgToggle: (Boolean) -> Unit,
    onBgToleranceChange: (Float) -> Unit,
    onBorderWidthChange: (Int) -> Unit,
    onBorderColorSelect: (Int) -> Unit,
    onShapeSelect: (StickerShape) -> Unit = {},
    onFrameStyleSelect: (BorderFrameStyle) -> Unit = {},
    onBadgePresetSelect: (BadgePresetStyle) -> Unit = {},
    onBadgeTextChange: (String) -> Unit = {},
    onBadgePositionSelect: (BadgePosition) -> Unit = {},
    onToggleTag: (String) -> Unit = {},
    onAddCustomTag: (String) -> Unit = {},
    onRemoveTag: (String) -> Unit = {}
) {
    val t = state.transform
    var customTagDraft by remember { mutableStateOf("") }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Visual Import Sources
        Surface(
            shape = MaterialTheme.shapes.large,
            color = MaterialTheme.colorScheme.surfaceContainer
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text("Visual Source", style = MaterialTheme.typography.titleSmall)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilledTonalButton(
                        onClick = onPickGallery,
                        modifier = Modifier.testTag("editor_pick_gallery")
                    ) {
                        Icon(Icons.Rounded.PhotoLibrary, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Gallery")
                    }
                    OutlinedButton(
                        onClick = onPickFile,
                        modifier = Modifier.testTag("editor_pick_file")
                    ) {
                        Icon(Icons.Rounded.FolderOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("GIF / MP4")
                    }
                    OutlinedButton(
                        onClick = onCaptureCamera,
                        modifier = Modifier.testTag("editor_capture_camera")
                    ) {
                        Icon(Icons.Rounded.CameraAlt, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Camera")
                    }
                }
            }
        }

        // Metadata (Name + Emojis)
        Surface(
            shape = MaterialTheme.shapes.large,
            color = MaterialTheme.colorScheme.surfaceContainer
        ) {
            Row(
                modifier = Modifier.padding(14.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(
                    value = state.name,
                    onValueChange = onNameChange,
                    label = { Text("Sticker Name") },
                    singleLine = true,
                    modifier = Modifier.weight(1.5f)
                )
                OutlinedTextField(
                    value = state.emojisText,
                    onValueChange = onEmojiChange,
                    label = { Text("Emojis (≤3)") },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
            }
        }

        // Tags & Quick Search Metadata
        Surface(
            shape = MaterialTheme.shapes.large,
            color = MaterialTheme.colorScheme.surfaceContainer
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            Icons.Rounded.LocalOffer,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp)
                        )
                        Text("Tags for Quick Search", style = MaterialTheme.typography.titleSmall)
                    }
                    Text(
                        "${state.tags.size}/${StickerTags.MAX_TAGS}",
                        style = MonoBadgeStyle,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    StickerTags.PRESETS.forEach { preset ->
                        val selected = state.tags.any { it.equals(preset, ignoreCase = true) }
                        FilterChip(
                            selected = selected,
                            onClick = { onToggleTag(preset) },
                            label = { Text("#$preset") },
                            modifier = Modifier.testTag("editor_tag_${preset.lowercase()}")
                        )
                    }
                    state.tags.filter { tag ->
                        StickerTags.PRESETS.none { it.equals(tag, ignoreCase = true) }
                    }.forEach { custom ->
                        FilterChip(
                            selected = true,
                            onClick = { onRemoveTag(custom) },
                            label = { Text("#$custom") },
                            trailingIcon = {
                                Icon(
                                    Icons.Rounded.Close,
                                    contentDescription = "Remove tag $custom",
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        )
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = customTagDraft,
                        onValueChange = { customTagDraft = it.take(StickerTags.MAX_TAG_LENGTH) },
                        label = { Text("Add custom tag") },
                        singleLine = true,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("editor_custom_tag_input")
                    )
                    FilledTonalButton(
                        onClick = {
                            onAddCustomTag(customTagDraft)
                            customTagDraft = ""
                        },
                        enabled = customTagDraft.isNotBlank() && state.tags.size < StickerTags.MAX_TAGS,
                        modifier = Modifier.testTag("editor_add_tag_button")
                    ) {
                        Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Add")
                    }
                }
            }
        }

        // Interactive Aspect Ratio Selector Grid (1:1, 4:3, 16:9, Custom + portrait/wide)
        InteractiveAspectRatioGrid(
            selectedPreset = t.aspectPreset,
            customWidth = t.customWidth,
            customHeight = t.customHeight,
            onSelectPreset = onSelectAspectPreset,
            onCustomDimensionsChange = onCustomDimensionsChange,
            onOpenFullSheet = onOpenAspectSheet
        )

        // Transform Controls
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
                    Text("Transform & Zoom", style = MaterialTheme.typography.titleSmall)
                    FilledTonalButton(
                        onClick = onOpenAspectSheet,
                        modifier = Modifier.testTag("editor_aspect_ratio_button")
                    ) {
                        Icon(Icons.Rounded.AspectRatio, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(t.fitMode.label)
                    }
                }

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    OutlinedButton(onClick = onRotate90) {
                        Icon(Icons.Rounded.RotateRight, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Rotate 90°")
                    }
                    OutlinedButton(onClick = onFlipH) {
                        Icon(Icons.Rounded.Flip, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Flip H")
                    }
                    OutlinedButton(onClick = onFlipV) {
                        Text("Flip V")
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("Zoom / Scale", style = MaterialTheme.typography.bodySmall)
                    Text("${(t.scale * 100).roundToInt()}%", style = MonoBadgeStyle, color = MaterialTheme.colorScheme.primary)
                }
                Slider(
                    value = t.scale,
                    onValueChange = onScaleChange,
                    valueRange = 0.4f..2.6f
                )
            }
        }

        // Background Removal & Canvas Fill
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
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Rounded.AutoFixHigh, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Column {
                            Text("Remove Edge Background", style = MaterialTheme.typography.titleSmall)
                            Text("Local flood-fill from image corners", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    Switch(checked = t.removeBackground, onCheckedChange = onRemoveBgToggle)
                }

                if (t.removeBackground) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("Removal Tolerance", style = MaterialTheme.typography.bodySmall)
                        Text("${(t.bgTolerance * 100).roundToInt()}%", style = MonoBadgeStyle, color = MaterialTheme.colorScheme.primary)
                    }
                    Slider(
                        value = t.bgTolerance,
                        onValueChange = onBgToleranceChange,
                        valueRange = 0.05f..0.48f
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Transparent Canvas", style = MaterialTheme.typography.titleSmall)
                    Switch(checked = t.transparentCanvas, onCheckedChange = onTransparentToggle)
                }

                if (!t.transparentCanvas) {
                    val palette = listOf(
                        Color.WHITE,
                        Color.parseColor("#111720"),
                        Color.parseColor("#10D9A0"),
                        Color.parseColor("#FF6B4A"),
                        Color.parseColor("#8B7CFF"),
                        Color.parseColor("#FFD166")
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        palette.forEach { argb ->
                            val selected = t.backgroundColorArgb == argb
                            Box(
                                modifier = Modifier
                                    .size(48.dp)
                                    .clip(CircleShape)
                                    .clickable { onBgColorSelect(argb) }
                                    .padding(6.dp)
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

        // Sticker Shape Mask
        Surface(
            shape = MaterialTheme.shapes.large,
            color = MaterialTheme.colorScheme.surfaceContainer
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text("Sticker Shape", style = MaterialTheme.typography.titleSmall)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    StickerShape.entries.forEach { shape ->
                        FilterChip(
                            selected = t.stickerShape == shape,
                            onClick = { onShapeSelect(shape) },
                            label = { Text(shape.label) },
                            modifier = Modifier.testTag("editor_shape_${shape.id}")
                        )
                    }
                }
            }
        }

        // Border Frame Style & Stroke Width
        Surface(
            shape = MaterialTheme.shapes.large,
            color = MaterialTheme.colorScheme.surfaceContainer
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("Border Frame", style = MaterialTheme.typography.titleSmall)
                    Text("${t.borderWidthPx} px", style = MonoBadgeStyle, color = MaterialTheme.colorScheme.primary)
                }
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    BorderFrameStyle.entries.forEach { style ->
                        FilterChip(
                            selected = t.borderFrameStyle == style,
                            onClick = { onFrameStyleSelect(style) },
                            label = { Text(style.label) },
                            modifier = Modifier.testTag("editor_frame_${style.id}")
                        )
                    }
                }
                Slider(
                    value = t.borderWidthPx.toFloat(),
                    onValueChange = { onBorderWidthChange(it.roundToInt()) },
                    valueRange = 0f..22f
                )
                if (t.borderWidthPx > 0 || t.borderFrameStyle == BorderFrameStyle.POLAROID) {
                    val strokeColors = listOf(
                        Color.WHITE,
                        Color.parseColor("#10D9A0"),
                        Color.parseColor("#FF6B4A"),
                        Color.parseColor("#FFD166"),
                        Color.parseColor("#8B7CFF"),
                        Color.parseColor("#111720")
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        strokeColors.forEach { argb ->
                            val selected = t.borderColorArgb == argb
                            Box(
                                modifier = Modifier
                                    .size(48.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .clickable { onBorderColorSelect(argb) }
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

        // Meme & Reaction Badge Presets
        Surface(
            shape = MaterialTheme.shapes.large,
            color = MaterialTheme.colorScheme.surfaceContainer
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text("Meme & Reaction Badges", style = MaterialTheme.typography.titleSmall)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    BadgePresetStyle.entries.forEach { badge ->
                        FilterChip(
                            selected = t.badgePreset == badge,
                            onClick = { onBadgePresetSelect(badge) },
                            label = { Text(badge.label) },
                            modifier = Modifier.testTag("editor_badge_${badge.id}")
                        )
                    }
                }
                if (t.badgePreset != BadgePresetStyle.NONE) {
                    OutlinedTextField(
                        value = t.badgeCustomText,
                        onValueChange = { onBadgeTextChange(it.take(12)) },
                        label = { Text("Badge Label (optional)") },
                        placeholder = { Text(t.badgePreset.defaultText) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Text("Badge Position", style = MaterialTheme.typography.bodySmall)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        BadgePosition.entries.forEach { pos ->
                            FilterChip(
                                selected = t.badgePosition == pos,
                                onClick = { onBadgePositionSelect(pos) },
                                label = { Text(pos.label) }
                            )
                        }
                    }
                }
            }
        }
    }
}
