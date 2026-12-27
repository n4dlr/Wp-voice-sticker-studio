package com.example.feature.export

import android.app.Activity
import android.content.Context
import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Archive
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Send
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.example.core.whatsapp.ExportPreparationResult
import com.example.core.whatsapp.PackValidationReport
import com.example.core.whatsapp.WhatsAppCompatibility
import com.example.core.whatsapp.WhatsAppEnvironmentInfo
import com.example.core.whatsapp.WhatsAppExportManager
import com.example.core.whatsapp.WhatsAppSpec
import com.example.data.preferences.SettingsStore
import com.example.data.repository.PackRepository
import com.example.domain.model.ExportStatus
import com.example.domain.model.StickerPack
import com.example.ui.components.EmptyStudioCard
import com.example.ui.components.MetricBadge
import com.example.ui.components.StudioPrimaryButton
import com.example.ui.components.StudioTopBar
import com.example.ui.theme.StatusError
import com.example.ui.theme.StatusSuccess
import com.example.ui.theme.StatusWarning
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

enum class ExportOutcomeState {
    IDLE,
    VALIDATING,
    READY,
    INVALID,
    WHATSAPP_NOT_INSTALLED,
    CANCELLED,
    ADDED_TO_WHATSAPP,
    ERROR
}

data class ExportUiState(
    val selectedPackId: String? = null,
    val env: WhatsAppEnvironmentInfo? = null,
    val outcome: ExportOutcomeState = ExportOutcomeState.IDLE,
    val headline: String = "Select a pack to validate and export",
    val detail: String = "",
    val report: PackValidationReport? = null,
    val warnings: List<String> = emptyList(),
    val soundStickerCount: Int = 0,
    val stagedPackId: String? = null,
    val stagedPackName: String? = null,
    val stagedDirPath: String? = null
)

class ExportViewModel(
    private val context: Context,
    private val packRepository: PackRepository,
    private val exportManager: WhatsAppExportManager,
    private val settingsStore: SettingsStore
) : ViewModel() {

    val packs: StateFlow<List<StickerPack>> = packRepository.allPacks
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _uiState = MutableStateFlow(ExportUiState(env = WhatsAppCompatibility.inspect(context)))
    val uiState: StateFlow<ExportUiState> = _uiState.asStateFlow()

    fun refreshEnvironment() {
        _uiState.value = _uiState.value.copy(env = WhatsAppCompatibility.inspect(context))
    }

    fun preparePack(packId: String) {
        viewModelScope.launch {
            val env = WhatsAppCompatibility.inspect(context)
            _uiState.value = ExportUiState(
                selectedPackId = packId,
                env = env,
                outcome = ExportOutcomeState.VALIDATING,
                headline = "Validating sticker pack & audio..."
            )
            val pack = packRepository.getPackWithStickers(packId)
            if (pack == null) {
                _uiState.value = _uiState.value.copy(
                    outcome = ExportOutcomeState.ERROR,
                    headline = "Sticker pack not found."
                )
                return@launch
            }
            val settings = settingsStore.settingsFlow.first()
            when (val res = exportManager.stageAndValidatePack(pack, settings.preferredAudioFormat, settings.exportWebpQuality)) {
                is ExportPreparationResult.Ready -> {
                    _uiState.value = _uiState.value.copy(
                        outcome = ExportOutcomeState.READY,
                        headline = "Ready for WhatsApp Export",
                        detail = "${pack.stickerCount} verified 512×512 WebP sticker(s), ${res.soundStickerCount} with sound attached.",
                        report = res.validationReport,
                        warnings = res.warnings,
                        soundStickerCount = res.soundStickerCount,
                        stagedPackId = res.packId,
                        stagedPackName = res.packName,
                        stagedDirPath = res.stagedDir.absolutePath
                    )
                }
                is ExportPreparationResult.Failed -> {
                    _uiState.value = _uiState.value.copy(
                        outcome = ExportOutcomeState.INVALID,
                        headline = "Validation Failed",
                        detail = res.message,
                        report = res.validationReport
                    )
                }
            }
        }
    }

    fun buildImportIntent(targetPackage: String? = null): Intent? {
        val s = _uiState.value
        val packId = s.stagedPackId ?: return null
        val packName = s.stagedPackName ?: return null
        return exportManager.buildEnableStickerPackIntent(packId, packName, targetPackage)
    }

    fun handleWhatsAppResult(resultCode: Int, data: Intent?) {
        val packId = _uiState.value.selectedPackId ?: return
        val validationError = data?.getStringExtra(WhatsAppSpec.EXTRA_VALIDATION_ERROR)
        when {
            resultCode == Activity.RESULT_OK -> {
                _uiState.value = _uiState.value.copy(
                    outcome = ExportOutcomeState.ADDED_TO_WHATSAPP,
                    headline = "Successfully Added to WhatsApp",
                    detail = "WhatsApp confirmed the sticker pack import. Older WhatsApp builds ignore sound attachments and display the visual sticker."
                )
                viewModelScope.launch { packRepository.markExportStatus(packId, ExportStatus.EXPORTED) }
            }
            !validationError.isNullOrBlank() -> {
                _uiState.value = _uiState.value.copy(
                    outcome = ExportOutcomeState.INVALID,
                    headline = "WhatsApp Rejected Pack",
                    detail = validationError
                )
                viewModelScope.launch { packRepository.markExportStatus(packId, ExportStatus.INVALID) }
            }
            else -> {
                _uiState.value = _uiState.value.copy(
                    outcome = ExportOutcomeState.CANCELLED,
                    headline = "Import Cancelled",
                    detail = "WhatsApp did not confirm adding this pack. You can try again or export a backup ZIP."
                )
                viewModelScope.launch { packRepository.markExportStatus(packId, ExportStatus.CANCELLED) }
            }
        }
    }

    fun markWhatsAppMissing() {
        _uiState.value = _uiState.value.copy(
            outcome = ExportOutcomeState.WHATSAPP_NOT_INSTALLED,
            headline = "WhatsApp Not Installed",
            detail = "Install WhatsApp or WhatsApp Business to import directly, or export a verified ZIP bundle below."
        )
    }

    fun exportBackupZip(onReadyIntent: (Intent) -> Unit) {
        val dirPath = _uiState.value.stagedDirPath ?: return
        val name = _uiState.value.stagedPackName ?: "sticker_pack"
        viewModelScope.launch {
            exportManager.createZipArchive(java.io.File(dirPath), name)
                .onSuccess { zip ->
                    onReadyIntent(exportManager.createShareFileIntent(zip, "application/zip"))
                }
                .onFailure { err ->
                    _uiState.value = _uiState.value.copy(
                        outcome = ExportOutcomeState.ERROR,
                        headline = "ZIP Export Failed",
                        detail = err.message ?: "Could not create ZIP archive."
                    )
                }
        }
    }
}

@Composable
fun ExportScreen(
    viewModel: ExportViewModel,
    initialPackId: String? = null,
    onBack: (() -> Unit)? = null
) {
    val context = LocalContext.current
    val packs by viewModel.packs.collectAsStateWithLifecycle()
    val state by viewModel.uiState.collectAsStateWithLifecycle()

    LaunchedEffect(initialPackId) {
        viewModel.refreshEnvironment()
        if (!initialPackId.isNullOrBlank()) {
            viewModel.preparePack(initialPackId)
        }
    }

    if (onBack != null) BackHandler(onBack = onBack)

    val importLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        viewModel.handleWhatsAppResult(result.resultCode, result.data)
    }

    Column(modifier = Modifier.fillMaxSize()) {
        StudioTopBar(
            title = "Import / Export",
            subtitle = "Official WhatsApp Sound Stickers Engine",
            onBack = onBack
        )

        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 800.dp),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // Live WhatsApp Environment Check
                state.env?.let { env ->
                    item {
                        Surface(
                            shape = MaterialTheme.shapes.large,
                            color = MaterialTheme.colorScheme.surfaceContainer
                        ) {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Icon(Icons.Rounded.Info, contentDescription = null, tint = MaterialTheme.colorScheme.tertiary)
                                    Text("Device Compatibility Check", style = MaterialTheme.typography.titleSmall)
                                }
                                Text(
                                    text = "WhatsApp: ${if (env.isWhatsAppInstalled) "Installed (${env.whatsAppVersionName ?: "yes"})" else "Not installed"} • " +
                                        "Business: ${if (env.isWhatsAppBusinessInstalled) "Installed" else "Not installed"}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    text = "Audio Encoder: ${if (env.deviceOpusEncoderSupported) "Opus (.opus) + AAC (.m4a) supported" else "AAC (.m4a without edts) fallback ready"} • API ${env.androidSdkInt}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (env.deviceOpusEncoderSupported) StatusSuccess else StatusWarning
                                )
                            }
                        }
                    }
                }

                // Pack selector
                item {
                    Text("Select Pack to Validate & Export", style = MaterialTheme.typography.titleMedium)
                }

                if (packs.isEmpty()) {
                    item {
                        EmptyStudioCard(
                            title = "No sticker packs available",
                            message = "Create a pack with 3–30 stickers first, then return here to validate and import into WhatsApp."
                        )
                    }
                } else {
                    items(packs, key = { it.id }) { pack ->
                        val selected = state.selectedPackId == pack.id
                        Surface(
                            shape = MaterialTheme.shapes.medium,
                            color = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainer,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { viewModel.preparePack(pack.id) }
                        ) {
                            Row(
                                modifier = Modifier.padding(14.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(pack.name, style = MaterialTheme.typography.titleSmall)
                                    Text(
                                        "${pack.stickerCount}/30 stickers • By ${pack.publisher}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                MetricBadge(label = if (selected) "Selected" else "Validate")
                            }
                        }
                    }
                }

                // Validation & Export Result Card
                if (state.outcome != ExportOutcomeState.IDLE) {
                    item {
                        val (accent, icon) = when (state.outcome) {
                            ExportOutcomeState.ADDED_TO_WHATSAPP, ExportOutcomeState.READY -> StatusSuccess to Icons.Rounded.CheckCircle
                            ExportOutcomeState.INVALID, ExportOutcomeState.ERROR -> StatusError to Icons.Rounded.ErrorOutline
                            ExportOutcomeState.CANCELLED, ExportOutcomeState.WHATSAPP_NOT_INSTALLED -> StatusWarning to Icons.Rounded.WarningAmber
                            ExportOutcomeState.VALIDATING -> MaterialTheme.colorScheme.primary to Icons.Rounded.Info
                            ExportOutcomeState.IDLE -> MaterialTheme.colorScheme.onSurfaceVariant to Icons.Rounded.Info
                        }
                        Surface(
                            shape = MaterialTheme.shapes.large,
                            color = accent.copy(alpha = 0.12f)
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    if (state.outcome == ExportOutcomeState.VALIDATING) {
                                        CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.dp)
                                    } else {
                                        Icon(icon, contentDescription = null, tint = accent)
                                    }
                                    Column {
                                        Text(state.headline, style = MaterialTheme.typography.titleMedium, color = accent)
                                        if (state.detail.isNotBlank()) {
                                            Text(state.detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface)
                                        }
                                    }
                                }

                                state.report?.blockingIssues?.forEach { issue ->
                                    Text(
                                        text = "• ${issue.stickerName?.let { "[$it] " }.orEmpty()}${issue.message}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = StatusError
                                    )
                                }
                                state.warnings.forEach { warn ->
                                    Text(
                                        text = "Note: $warn",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = StatusWarning
                                    )
                                }

                                if (state.outcome == ExportOutcomeState.READY || state.outcome == ExportOutcomeState.CANCELLED || state.outcome == ExportOutcomeState.WHATSAPP_NOT_INSTALLED) {
                                    StudioPrimaryButton(
                                        label = "Add to WhatsApp",
                                        icon = Icons.Rounded.Send,
                                        onClick = {
                                            val env = state.env
                                            if (env == null || !env.hasAnyWhatsApp) {
                                                viewModel.markWhatsAppMissing()
                                                return@StudioPrimaryButton
                                            }
                                            val targetPkg = if (env.isWhatsAppInstalled) WhatsAppSpec.PACKAGE_WHATSAPP else WhatsAppSpec.PACKAGE_WHATSAPP_BUSINESS
                                            val intent = viewModel.buildImportIntent(targetPkg)
                                            if (intent != null) {
                                                runCatching { importLauncher.launch(intent) }
                                                    .onFailure { viewModel.markWhatsAppMissing() }
                                            }
                                        },
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .testTag("export_add_to_whatsapp_button")
                                    )
                                    OutlinedButton(
                                        onClick = {
                                            viewModel.exportBackupZip { shareIntent ->
                                                context.startActivity(Intent.createChooser(shareIntent, "Share Sticker Pack ZIP"))
                                            }
                                        },
                                        shape = RoundedCornerShape(16.dp),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(48.dp)
                                            .testTag("export_zip_button")
                                    ) {
                                        Icon(Icons.Rounded.Archive, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(Modifier.width(8.dp))
                                        Text("Export Verified ZIP Archive")
                                    }
                                }
                            }
                        }
                    }
                }

                // Official Spec Transparency Card
                item {
                    Surface(
                        shape = MaterialTheme.shapes.large,
                        color = MaterialTheme.colorScheme.surfaceContainer
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text("Verified WhatsApp Requirements", style = MaterialTheme.typography.titleSmall)
                            Text("• Static stickers: 512×512 px WebP, transparent bg, ≤ 100 KB.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text("• Tray icon: 96×96 px PNG/WebP, ≤ 50 KB.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text("• Pack size: 3 to 30 stickers; never mix static and animated.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text("• Sound Stickers: optional sticker_sound_file_name column (.opus recommended or .m4a without edts edit list), ≤ 10.00s, ≤ 256 KB.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text("• Older WhatsApp versions ignore sound files and import the visual sticker safely.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }
    }
}
