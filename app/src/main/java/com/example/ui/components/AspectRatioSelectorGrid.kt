package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.core.common.AspectRatioEngine
import com.example.core.common.AspectRatioPreset
import com.example.ui.theme.MonoBadgeStyle

private data class RatioTileSpec(
    val preset: AspectRatioPreset,
    val title: String,
    val subtitle: String,
    val boxWidthDp: Float,
    val boxHeightDp: Float
)

private val primaryRatioTiles = listOf(
    RatioTileSpec(AspectRatioPreset.SQUARE, "1:1", "Square", 22f, 22f),
    RatioTileSpec(AspectRatioPreset.FOUR_THREE, "4:3", "Landscape", 26f, 19.5f),
    RatioTileSpec(AspectRatioPreset.SIXTEEN_NINE, "16:9", "Wide", 30f, 17f),
    RatioTileSpec(AspectRatioPreset.CUSTOM, "Custom", "W × H", 24f, 20f)
)

private val secondaryRatioTiles = listOf(
    RatioTileSpec(AspectRatioPreset.THREE_FOUR, "3:4", "Portrait", 18f, 24f),
    RatioTileSpec(AspectRatioPreset.NINE_SIXTEEN, "9:16", "Tall", 15f, 26f),
    RatioTileSpec(AspectRatioPreset.THREE_TWO, "3:2", "Classic", 27f, 18f),
    RatioTileSpec(AspectRatioPreset.TWENTYONE_NINE, "21:9", "Cinema", 32f, 14f)
)

/**
 * Interactive Aspect Ratio Selector Grid allowing instant toggling between
 * 1:1, 4:3, 16:9, Custom dimensions, and portrait/ultra-wide presets with live preview updates.
 */
@Composable
fun InteractiveAspectRatioGrid(
    selectedPreset: AspectRatioPreset,
    customWidth: Int,
    customHeight: Int,
    onSelectPreset: (AspectRatioPreset) -> Unit,
    onCustomDimensionsChange: (width: Int, height: Int) -> Unit,
    onOpenFullSheet: () -> Unit,
    modifier: Modifier = Modifier
) {
    var widthInput by remember(customWidth) { mutableStateOf(customWidth.toString()) }
    var heightInput by remember(customHeight) { mutableStateOf(customHeight.toString()) }

    val activeDims = AspectRatioEngine.computeCanvasDimensions(selectedPreset, customWidth, customHeight)

    Surface(
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Aspect Ratio",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "Canvas ${activeDims.label()} • WA Export 512×512",
                        style = MonoBadgeStyle,
                        color = MaterialTheme.colorScheme.tertiary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                        .clickable(onClick = onOpenFullSheet)
                        .padding(horizontal = 12.dp, vertical = 12.dp)
                        .testTag("aspect_grid_more_options"),
                    contentAlignment = Alignment.Center
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Tune,
                            contentDescription = "Scaling and WhatsApp export options",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = "Fit / Crop",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }

            // Primary 4-column grid: 1:1, 4:3, 16:9, Custom
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                primaryRatioTiles.forEach { tile ->
                    RatioGridTile(
                        spec = tile,
                        selected = selectedPreset == tile.preset,
                        onClick = { onSelectPreset(tile.preset) },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("aspect_tile_${tile.preset.id.replace(':', '_')}")
                    )
                }
            }

            // Secondary row: 3:4, 9:16, 3:2, 21:9
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                secondaryRatioTiles.forEach { tile ->
                    RatioGridTile(
                        spec = tile,
                        selected = selectedPreset == tile.preset,
                        onClick = { onSelectPreset(tile.preset) },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("aspect_tile_${tile.preset.id.replace(':', '_')}")
                    )
                }
            }

            // Inline Custom W × H editor with live canvas preview updates
            AnimatedVisibility(
                visible = selectedPreset == AspectRatioPreset.CUSTOM,
                enter = fadeIn() + expandVertically(),
                exit = fadeOut() + shrinkVertically()
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedTextField(
                            value = widthInput,
                            onValueChange = { raw ->
                                val filtered = raw.filter { it.isDigit() }.take(4)
                                widthInput = filtered
                                val w = filtered.toIntOrNull()
                                if (w != null && w in AspectRatioEngine.MIN_CUSTOM_DIM..AspectRatioEngine.MAX_CUSTOM_DIM) {
                                    onCustomDimensionsChange(w, customHeight)
                                }
                            },
                            label = { Text("Width px") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("aspect_custom_width_input")
                        )
                        Text(
                            text = "×",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        OutlinedTextField(
                            value = heightInput,
                            onValueChange = { raw ->
                                val filtered = raw.filter { it.isDigit() }.take(4)
                                heightInput = filtered
                                val h = filtered.toIntOrNull()
                                if (h != null && h in AspectRatioEngine.MIN_CUSTOM_DIM..AspectRatioEngine.MAX_CUSTOM_DIM) {
                                    onCustomDimensionsChange(customWidth, h)
                                }
                            },
                            label = { Text("Height px") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("aspect_custom_height_input")
                        )
                    }
                    Text(
                        text = "Enter 64–2048 px. Canvas updates live; WhatsApp export adds transparent padding automatically.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
private fun RatioGridTile(
    spec: RatioTileSpec,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val bgColor by animateColorAsState(
        targetValue = if (selected) {
            MaterialTheme.colorScheme.primaryContainer
        } else {
            MaterialTheme.colorScheme.surfaceContainerHigh
        },
        animationSpec = spring(stiffness = 420f),
        label = "ratio_bg"
    )
    val borderColor by animateColorAsState(
        targetValue = if (selected) {
            MaterialTheme.colorScheme.primary
        } else {
            MaterialTheme.colorScheme.outlineVariant
        },
        animationSpec = spring(stiffness = 420f),
        label = "ratio_border"
    )
    val shapeTint = if (selected) {
        MaterialTheme.colorScheme.primary
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant
    }

    Column(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .background(bgColor)
            .border(if (selected) 1.5.dp else 1.dp, borderColor, RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 10.dp, horizontal = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Box(
            modifier = Modifier.height(30.dp),
            contentAlignment = Alignment.Center
        ) {
            Box(
                modifier = Modifier
                    .width(spec.boxWidthDp.dp)
                    .height(spec.boxHeightDp.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(shapeTint.copy(alpha = if (selected) 0.25f else 0.08f))
                    .border(1.5.dp, shapeTint, RoundedCornerShape(4.dp))
            )
        }
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = spec.title,
            style = MonoBadgeStyle,
            color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
            maxLines = 1
        )
        Text(
            text = spec.subtitle,
            style = MaterialTheme.typography.bodySmall,
            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}
