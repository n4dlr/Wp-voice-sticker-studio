package com.example.feature.editor

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.core.common.AspectRatioEngine
import com.example.core.common.AspectRatioPreset
import com.example.core.common.FitMode
import com.example.core.image.VisualTransform
import com.example.ui.components.StudioPrimaryButton
import com.example.ui.theme.MonoBadgeStyle

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun EditorAspectRatioSheet(
    current: VisualTransform,
    onApply: (AspectRatioPreset, Int, Int, FitMode, Boolean) -> Unit,
    onDismiss: () -> Unit
) {
    var selectedPreset by remember { mutableStateOf(current.aspectPreset) }
    var customW by remember { mutableStateOf(current.customWidth.toString()) }
    var customH by remember { mutableStateOf(current.customHeight.toString()) }
    var fitMode by remember { mutableStateOf(current.fitMode) }
    var cropOnWaExport by remember { mutableStateOf(current.cropToSquareOnExport) }

    val parsedW = (customW.toIntOrNull() ?: 512).coerceIn(AspectRatioEngine.MIN_CUSTOM_DIM, AspectRatioEngine.MAX_CUSTOM_DIM)
    val parsedH = (customH.toIntOrNull() ?: 512).coerceIn(AspectRatioEngine.MIN_CUSTOM_DIM, AspectRatioEngine.MAX_CUSTOM_DIM)
    val dims = AspectRatioEngine.computeCanvasDimensions(selectedPreset, parsedW, parsedH)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Aspect Ratio Engine",
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = "Canvas: ${dims.label()}",
                    style = MonoBadgeStyle,
                    color = MaterialTheme.colorScheme.tertiary
                )
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                AspectRatioPreset.entries.forEach { preset ->
                    FilterChip(
                        selected = selectedPreset == preset,
                        onClick = { selectedPreset = preset },
                        label = { Text(preset.label) }
                    )
                }
            }

            if (selectedPreset == AspectRatioPreset.CUSTOM) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    OutlinedTextField(
                        value = customW,
                        onValueChange = { customW = it.filter { ch -> ch.isDigit() }.take(4) },
                        label = { Text("Width (px)") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = customH,
                        onValueChange = { customH = it.filter { ch -> ch.isDigit() }.take(4) },
                        label = { Text("Height (px)") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(1f)
                    )
                }
                Text(
                    text = "Range: 64–2048 px. Internal canvas keeps your exact custom ratio.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Text(
                text = "Scaling Mode",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                FitMode.entries.forEach { mode ->
                    FilterChip(
                        selected = fitMode == mode,
                        onClick = { fitMode = mode },
                        label = { Text(mode.label) }
                    )
                }
            }
            Text(
                text = fitMode.description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                    Text(
                        text = "Crop to Square on WhatsApp Export",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "WhatsApp requires 512×512 px. When off, non-square stickers preserve full artwork with transparent padding.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(
                    checked = cropOnWaExport,
                    onCheckedChange = { cropOnWaExport = it }
                )
            }

            StudioPrimaryButton(
                label = "Apply Dimensions",
                onClick = {
                    onApply(selectedPreset, parsedW, parsedH, fitMode, cropOnWaExport)
                    onDismiss()
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
            )
        }
    }
}
