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
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.example.core.common.TimeFormat
import com.example.core.whatsapp.ExportDiagnostics
import com.example.core.whatsapp.ExportPreparationResult
import com.example.core.whatsapp.PackValidationReport
import com.example.core.whatsapp.ValidationIssueCode
import com.example.core.whatsapp.WhatsAppCompatibility
import com.example.core.whatsapp.WhatsAppEnvironmentInfo
import com.example.core.whatsapp.WhatsAppExportManager
import com.example.core.whatsapp.WhatsAppSpec
import com.example.data.preferences.SettingsStore
import com.example.data.repository.PackRepository
import com.example.data.repository.StickerRepository
import com.example.domain.model.ExportStatus
import com.example.domain.model.StickerPack
import com.example.ui.components.EmptyStudioCard
import com.example.ui.components.MetricBadge
import com.example.ui.components.StudioPrimaryButton
import com.example.ui.components.StudioTopBar
import com.example.ui.theme.MonoBadgeStyle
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
    val includeAudio: Boolean = true,
    val targetPackage: String? = null,
    val outcome: ExportOutcomeState = ExportOutcomeState.IDLE,
    val headline: String = "Select a pack to validate and export",
    val detail: String = "",
    val report: PackValidationReport? = null,
    val warnings: List<String> = emptyList(),
    val diagnostics: ExportDiagnostics? = null,
    val soundStickerCount: Int = 0,
    val stagedPackId: String? = null,
    val stagedPackName: String? = null,
    val stagedDirPath: String? = null,
    val whatsappRejectedWithSound: Boolean = false
)

class ExportViewModel(
    private val context: Context,
    private val packRepository: PackRepository,
    private val stickerRepository: StickerRepository,
    private val exportManager: WhatsAppExportManager,
    private val settingsStore: SettingsStore
) : ViewModel() {

    val packs: StateFlow<List<StickerPack>> = packRepository.allPacks
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _uiState = MutableStateFlow(initInitialState(context))
    val uiState: StateFlow<ExportUiState> = _uiState.asStateFlow()

    private fun initInitialState(ctx: Context): ExportUiState {
        val env = WhatsAppCompatibility.inspect(ctx)
        val defaultPkg = when {
            env.isWhatsAppInstalled -> WhatsAppSpec.PACKAGE_WHATSAPP
            env.isWhatsAppBusinessInstalled -> WhatsAppSpec.PACKAGE_WHATSAPP_BUSINESS
            else -> null
        }
        return ExportUiState(env = env, targetPackage = defaultPkg)
    }

    fun refreshEnvironment() {
        val env = WhatsAppCompatibility.inspect(context)
        val currentTarget = _uiState.value.targetPackage
        val resolvedTarget = when {
            currentTarget == WhatsAppSpec.PACKAGE_WHATSAPP && env.isWhatsAppInstalled -> currentTarget
            currentTarget == WhatsAppSpec.PACKAGE_WHATSAPP_BUSINESS && env.isWhatsAppBusinessInstalled -> currentTarget
            env.isWhatsAppInstalled -> WhatsAppSpec.PACKAGE_WHATSAPP
            env.isWhatsAppBusinessInstalled -> WhatsAppSpec.PACKAGE_WHATSAPP_BUSINESS
            else -> null
        }
        _uiState.value = _uiState.value.copy(env = env, targetPackage = resolvedTarget)
    }

    fun setIncludeAudio(includeAudio: Boolean) {
        if (_uiState.value.includeAudio == includeAudio) return
        _uiState.value = _uiState.value.copy(
            includeAudio = includeAudio,
            whatsappRejectedWithSound = false
        )
        val selectedId = _uiState.value.selectedPackId
        if (!selectedId.isNullOrBlank()) {
            preparePack(selectedId, bumpVersion = true, includeAudioOverride = includeAudio)
        }
    }

    fun setTargetPackage(pkg: String?) {
        _uiState.value = _uiState.value.copy(targetPackage = pkg)
    }

    fun preparePack(
        packId: String,
        bumpVersion: Boolean = false,
        includeAudioOverride: Boolean? = null
    ) {
        val useAudio = includeAudioOverride ?: _uiState.value.includeAudio
        viewModelScope.launch {
            val env = WhatsAppCompatibility.inspect(context)
            val resolvedTarget = _uiState.value.targetPackage ?: when {
                env.isWhatsAppInstalled -> WhatsAppSpec.PACKAGE_WHATSAPP
                env.isWhatsAppBusinessInstalled -> WhatsAppSpec.PACKAGE_WHATSAPP_BUSINESS
                else -> null
            }
            _uiState.value = _uiState.value.copy(
                selectedPackId = packId,
                env = env,
                includeAudio = useAudio,
                targetPackage = resolvedTarget,
                outcome = ExportOutcomeState.VALIDATING,
                headline = if (useAudio) "Validating sound sticker pack..." else "Validating visual-only sticker pack...",
                detail = "",
                report = null,
                warnings = emptyList(),
                whatsappRejectedWithSound = false
            )
            val pack = packRepository.getPackWithStickers(packId)
            if (pack == null) {
                _uiState.value = _uiState.value.copy(
                    outcome = ExportOutcomeState.ERROR,
                    headline = "Sticker pack not found."
                )
                return@launch
            }
            val version = if (bumpVersion) {
                packRepository.bumpImageDataVersion(packId)
            } else {
                pack.imageDataVersion
            }
            val settings = settingsStore.settingsFlow.first()
            when (
                val res = exportManager.stageAndValidatePack(
                    pack = pack,
                    preferredAudioFormat = settings.preferredAudioFormat,
                    webpQuality = settings.exportWebpQuality,
                    includeAudio = useAudio,
                    imageDataVersionOverride = version
                )
            ) {
                is ExportPreparationResult.Ready -> {
                    val modeLabel = if (res.includeAudio && res.soundStickerCount > 0) {
                        "${res.soundStickerCount} with sound attached"
                    } else {
                        "Visual-only compatible mode"
                    }
                    _uiState.value = _uiState.value.copy(
                        outcome = ExportOutcomeState.READY,
                        headline = "Ready for WhatsApp Import",
                        detail = "${pack.stickerCount} verified 512×512 WebP stickers • $modeLabel.",
                        report = res.validationReport,
                        warnings = res.warnings,
                        diagnostics = res.diagnostics,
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
                        report = res.validationReport,
                        warnings = res.warnings,
                        diagnostics = res.diagnostics,
                        stagedPackId = null
                    )
                }
            }
        }
    }

    fun duplicateToMeetMinimum() {
        val packId = _uiState.value.selectedPackId ?: return
        viewModelScope.launch {
            val count = packRepository.padPackToMinimumStickers(
                packId = packId,
                stickerRepository = stickerRepository,
                minCount = WhatsAppSpec.MIN_STICKERS_PER_PACK
            )
            if (count >= WhatsAppSpec.MIN_STICKERS_PER_PACK) {
                preparePack(packId, bumpVersion = true)
            } else {
                _uiState.value = _uiState.value.copy(
                    outcome = ExportOutcomeState.INVALID,
                    headline = "Add at least 1 sticker first",
                    detail = "A pack must contain at least 1 sticker before duplicating to reach WhatsApp's 3-sticker minimum."
                )
            }
        }
    }

    fun buildImportIntent(explicitPackage: String? = _uiState.value.targetPackage): Intent? {
        val s = _uiState.value
        val packId = s.stagedPackId ?: return null
        val packName = s.stagedPackName ?: return null
        return exportManager.buildEnableStickerPackIntent(packId, packName, explicitPackage)
    }

    fun handleWhatsAppResult(resultCode: Int, data: Intent?) {
        val state = _uiState.value
        val packId = state.selectedPackId ?: return
        val validationError = data?.getStringExtra(WhatsAppSpec.EXTRA_VALIDATION_ERROR)
        when {
            resultCode == Activity.RESULT_OK -> {
                val note = if (state.includeAudio && state.soundStickerCount > 0) {
                    "WhatsApp confirmed the sticker pack import. Newer builds play attached audio; older builds keep the visual sticker."
                } else {
                    "WhatsApp confirmed the visual-only sticker pack import."
                }
                _uiState.value = state.copy(
                    outcome = ExportOutcomeState.ADDED_TO_WHATSAPP,
                    headline = "Added to WhatsApp",
                    detail = note,
                    whatsappRejectedWithSound = false
                )
                viewModelScope.launch { packRepository.markExportStatus(packId, ExportStatus.EXPORTED) }
            }
            !validationError.isNullOrBlank() -> {
                _uiState.value = state.copy(
                    outcome = ExportOutcomeState.INVALID,
                    headline = "WhatsApp Rejected Pack",
                    detail = validationError,
                    whatsappRejectedWithSound = state.includeAudio && state.soundStickerCount > 0
                )
                viewModelScope.launch { packRepository.markExportStatus(packId, ExportStatus.INVALID) }
            }
            else -> {
                _uiState.value = state.copy(
                    outcome = ExportOutcomeState.CANCELLED,
                    headline = "Import Cancelled",
                    detail = "WhatsApp did not confirm adding this pack. If it showed an error dialog, switch to Visual-Only Mode and retry."
                )
                viewModelScope.launch { packRepository.markExportStatus(packId, ExportStatus.CANCELLED) }
            }
        }
    }

    fun markWhatsAppMissing(extraDetail: String? = null) {
        _uiState.value = _uiState.value.copy(
            outcome = ExportOutcomeState.WHATSAPP_NOT_INSTALLED,
            headline = "WhatsApp Import Unavailable",
            detail = extraDetail ?: "Install WhatsApp or WhatsApp Business to import directly, or export a verified ZIP bundle below."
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

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ExportScreen(
    viewModel: ExportViewModel,
    initialPackId: String? = null,
    onOpenPack: ((String) -> Unit)? = null,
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

    fun launchWhatsAppImport() {
        val env = state.env
        val primaryIntent = viewModel.buildImportIntent(state.targetPackage)
        if (primaryIntent == null) {
            if (!state.selectedPackId.isNullOrBlank()) {
                viewModel.preparePack(state.selectedPackId!!)
            }
            return
        }
        val launchedTargeted = runCatching {
            importLauncher.launch(primaryIntent)
        }.isSuccess

        if (!launchedTargeted) {
            // Safe fallback: let Android resolve any app supporting ENABLE_STICKER_PACK
            val untargeted = viewModel.buildImportIntent(explicitPackage = null)
            val launchedFallback = untargeted != null && runCatching {
                importLauncher.launch(Intent.createChooser(untargeted, "Add Sticker Pack to WhatsApp"))
            }.isSuccess
            if (!launchedFallback) {
                viewModel.markWhatsAppMissing(
                    if (env?.hasAnyWhatsApp == true) {
                        "Your installed WhatsApp build did not accept the sticker pack intent. Update WhatsApp and try again."
                    } else {
                        "Install WhatsApp or WhatsApp Business to import directly, or export a verified ZIP bundle below."
                    }
                )
            }
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        StudioTopBar(
            title = "Import / Export",
            subtitle = "Official WhatsApp Sticker Pack Engine",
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
                                        "Business: ${if (env.isWhatsAppBusinessInstalled) "Installed (${env.whatsAppBusinessVersionName ?: "yes"})" else "Not installed"}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    text = "Audio Encoder: ${if (env.deviceOpusEncoderSupported) "Opus (.opus) + AAC (.m4a) supported" else "AAC (.m4a without edts) fallback ready"} • API ${env.androidSdkInt}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (env.deviceOpusEncoderSupported) StatusSuccess else StatusWarning
                                )
                                if (env.isBelowRecommendedVersion) {
                                    Text(
                                        text = "Tip: Installed WhatsApp is older than ${WhatsAppCompatibility.MIN_SOUND_STICKER_VERSION_NOTE}. Sound stickers may require a newer WhatsApp build; Visual-Only mode remains supported.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = StatusWarning
                                    )
                                }
                                if (env.isWhatsAppInstalled && env.isWhatsAppBusinessInstalled) {
                                    Spacer(Modifier.height(2.dp))
                                    Text("Import Target", style = MaterialTheme.typography.labelMedium)
                                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        FilterChip(
                                            selected = state.targetPackage == WhatsAppSpec.PACKAGE_WHATSAPP,
                                            onClick = { viewModel.setTargetPackage(WhatsAppSpec.PACKAGE_WHATSAPP) },
                                            label = { Text("WhatsApp") },
                                            modifier = Modifier.testTag("export_target_whatsapp")
                                        )
                                        FilterChip(
                                            selected = state.targetPackage == WhatsAppSpec.PACKAGE_WHATSAPP_BUSINESS,
                                            onClick = { viewModel.setTargetPackage(WhatsAppSpec.PACKAGE_WHATSAPP_BUSINESS) },
                                            label = { Text("WhatsApp Business") },
                                            modifier = Modifier.testTag("export_target_business")
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // Export Compatibility Mode Selector
                item {
                    Surface(
                        shape = MaterialTheme.shapes.large,
                        color = MaterialTheme.colorScheme.surfaceContainer
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text("Import Mode", style = MaterialTheme.typography.titleSmall)
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                FilterChip(
                                    selected = state.includeAudio,
                                    onClick = { viewModel.setIncludeAudio(true) },
                                    leadingIcon = { Icon(Icons.Rounded.GraphicEq, contentDescription = null, modifier = Modifier.size(18.dp)) },
                                    label = { Text("Sound Stickers (Audio)") },
                                    modifier = Modifier.testTag("export_mode_sound")
                                )
                                FilterChip(
                                    selected = !state.includeAudio,
                                    onClick = { viewModel.setIncludeAudio(false) },
                                    leadingIcon = { Icon(Icons.Rounded.Image, contentDescription = null, modifier = Modifier.size(18.dp)) },
                                    label = { Text("Visual Only (All WhatsApp)") },
                                    modifier = Modifier.testTag("export_mode_visual_only")
                                )
                            }
                            Text(
                                text = if (state.includeAudio) {
                                    "Attaches .opus or edts-free .m4a via sticker_sound_file_name. If WhatsApp rejects the pack, switch to Visual Only."
                                } else {
                                    "Omits sound files and audio columns so every WhatsApp version accepts the pack as standard 512×512 stickers."
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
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
                        val countOk = pack.stickerCount in WhatsAppSpec.MIN_STICKERS_PER_PACK..WhatsAppSpec.MAX_STICKERS_PER_PACK
                        Surface(
                            shape = MaterialTheme.shapes.medium,
                            color = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainer,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { viewModel.preparePack(pack.id) }
                                .testTag("export_pack_row_${pack.id}")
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
                                MetricBadge(
                                    label = if (selected) "Selected" else if (countOk) "Validate" else "Need 3+",
                                    color = if (countOk) MaterialTheme.colorScheme.primary else StatusWarning
                                )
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
                        val tooFewStickers = state.report?.blockingIssues?.any {
                            it.code == ValidationIssueCode.PACK_TOO_FEW_STICKERS
                        } == true
                        val hasExistingPackStickers = (state.diagnostics?.stickerCount ?: 0) in 1 until WhatsAppSpec.MIN_STICKERS_PER_PACK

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

                                // Compact Pre-Flight Diagnostics
                                state.diagnostics?.let { diag ->
                                    Surface(
                                        shape = RoundedCornerShape(12.dp),
                                        color = MaterialTheme.colorScheme.surfaceContainerLowest,
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Column(
                                            modifier = Modifier.padding(10.dp),
                                            verticalArrangement = Arrangement.spacedBy(2.dp)
                                        ) {
                                            Text(
                                                text = "ID: ${diag.packId} • v${diag.imageDataVersion} • " +
                                                    if (diag.includeAudio) "Audio(${diag.soundStickerCount})" else "Visual-Only",
                                                style = MonoBadgeStyle,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                            Text(
                                                text = "Tray: ${TimeFormat.formatBytes(diag.trayBytes)} • Max WebP: ${TimeFormat.formatBytes(diag.maxWebpBytes)} • Total: ${TimeFormat.formatBytes(diag.totalPackBytes)}",
                                                style = MonoBadgeStyle,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                }

                                // Quick fixes when pack has fewer than 3 stickers
                                if (tooFewStickers && state.selectedPackId != null) {
                                    if (hasExistingPackStickers) {
                                        StudioPrimaryButton(
                                            label = "Duplicate to Reach 3 Stickers",
                                            icon = Icons.Rounded.ContentCopy,
                                            onClick = { viewModel.duplicateToMeetMinimum() },
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .testTag("export_pad_to_three_button")
                                        )
                                    }
                                    if (onOpenPack != null) {
                                        OutlinedButton(
                                            onClick = { onOpenPack(state.selectedPackId!!) },
                                            shape = RoundedCornerShape(16.dp),
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(48.dp)
                                                .testTag("export_open_pack_button")
                                        ) {
                                            Icon(Icons.Rounded.FolderOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                                            Spacer(Modifier.width(8.dp))
                                            Text("Open Pack to Add Stickers")
                                        }
                                    }
                                }

                                // Fallback button if WhatsApp rejected Sound Stickers mode
                                if (state.outcome == ExportOutcomeState.INVALID && state.whatsappRejectedWithSound) {
                                    StudioPrimaryButton(
                                        label = "Retry in Visual-Only Mode (No Audio)",
                                        icon = Icons.Rounded.Image,
                                        onClick = { viewModel.setIncludeAudio(false) },
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .testTag("export_retry_visual_only_button")
                                    )
                                }

                                // Primary Import & Retry Controls
                                val canLaunchImport = state.stagedPackId != null && (
                                    state.outcome == ExportOutcomeState.READY ||
                                        state.outcome == ExportOutcomeState.CANCELLED ||
                                        state.outcome == ExportOutcomeState.WHATSAPP_NOT_INSTALLED ||
                                        (state.outcome == ExportOutcomeState.INVALID && state.report?.isValid == true)
                                    )
                                if (canLaunchImport) {
                                    StudioPrimaryButton(
                                        label = if (state.includeAudio && state.soundStickerCount > 0) {
                                            "Add Sound Pack to WhatsApp"
                                        } else {
                                            "Add Sticker Pack to WhatsApp"
                                        },
                                        icon = Icons.AutoMirrored.Rounded.Send,
                                        onClick = { launchWhatsAppImport() },
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .testTag("export_add_to_whatsapp_button")
                                    )
                                }

                                if (state.stagedDirPath != null && state.outcome != ExportOutcomeState.VALIDATING) {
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
                            Text("• Tip: Sharing a single .webp file sends it as a photo — always import via a Sticker Pack above.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }
    }
}
