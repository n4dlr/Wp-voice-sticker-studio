package com.example.feature.stickers

import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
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
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Inventory2
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import coil.compose.AsyncImage
import com.example.R
import com.example.core.audio.AudioDecoder
import com.example.core.audio.AudioPreviewPlayer
import com.example.core.common.TimeFormat
import com.example.core.whatsapp.WhatsAppExportManager
import com.example.data.repository.PackRepository
import com.example.data.repository.StickerRepository
import com.example.domain.model.ExportStatus
import com.example.domain.model.Sticker
import com.example.domain.model.StickerPack
import com.example.ui.components.EmptyStudioCard
import com.example.ui.components.MetricBadge
import com.example.ui.components.StatusPill
import com.example.ui.components.StudioTopBar
import com.example.widget.VoiceStickerWidgetProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

enum class StickerFilter(val label: String) {
    ALL("All"),
    FAVORITES("Favorites"),
    WITH_AUDIO("With Audio"),
    READY("Ready"),
    DRAFT("Draft")
}

enum class StickerSort(val label: String) {
    NEWEST("Newest"),
    NAME("Name"),
    DURATION("Duration")
}

class MyStickersViewModel(
    private val stickerRepository: StickerRepository,
    private val packRepository: PackRepository,
    private val audioDecoder: AudioDecoder,
    private val exportManager: WhatsAppExportManager
) : ViewModel() {

    val availablePacks: StateFlow<List<StickerPack>> = packRepository.allPacks
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _query = MutableStateFlow("")
    val query: StateFlow<String> = _query.asStateFlow()

    private val _selectedTag = MutableStateFlow<String?>(null)
    val selectedTag: StateFlow<String?> = _selectedTag.asStateFlow()

    private val _filter = MutableStateFlow(StickerFilter.ALL)
    val filter: StateFlow<StickerFilter> = _filter.asStateFlow()

    private val _sort = MutableStateFlow(StickerSort.NEWEST)
    val sort: StateFlow<StickerSort> = _sort.asStateFlow()

    val availableTags: StateFlow<List<String>> = stickerRepository.allStickers
        .map { all ->
            all.flatMap { it.tags }.distinctBy { it.lowercase() }.sorted()
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val player = AudioPreviewPlayer()
    private val _playingStickerId = MutableStateFlow<String?>(null)
    val playingStickerId: StateFlow<String?> = _playingStickerId.asStateFlow()

    val stickers: StateFlow<List<Sticker>> = combine(
        stickerRepository.allStickers,
        _query,
        _filter,
        _sort,
        _selectedTag
    ) { all, q, filter, sort, tagFilter ->
        val filtered = all.filter { s ->
            val matchesQuery = s.matchesQuery(q)
            val matchesTag = tagFilter == null || s.tags.any { it.equals(tagFilter, ignoreCase = true) }
            val matchesFilter = when (filter) {
                StickerFilter.ALL -> true
                StickerFilter.FAVORITES -> s.isFavorite
                StickerFilter.WITH_AUDIO -> s.hasAudio
                StickerFilter.READY -> s.exportStatus == ExportStatus.READY || s.exportStatus == ExportStatus.EXPORTED
                StickerFilter.DRAFT -> s.exportStatus == ExportStatus.DRAFT
            }
            matchesQuery && matchesTag && matchesFilter
        }
        when (sort) {
            StickerSort.NEWEST -> filtered.sortedByDescending { it.updatedAt }
            StickerSort.NAME -> filtered.sortedBy { it.name.lowercase() }
            StickerSort.DURATION -> filtered.sortedByDescending { it.audioDurationMs }
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    fun setQuery(value: String) { _query.value = value }
    fun setSelectedTag(tag: String?) { _selectedTag.value = if (_selectedTag.value == tag) null else tag }
    fun setFilter(value: StickerFilter) { _filter.value = value }
    fun setSort(value: StickerSort) { _sort.value = value }

    fun duplicate(stickerId: String) {
        viewModelScope.launch { stickerRepository.duplicate(stickerId) }
    }

    fun delete(stickerId: String, onDeleted: () -> Unit = {}) {
        if (_playingStickerId.value == stickerId) {
            player.stop()
            _playingStickerId.value = null
        }
        viewModelScope.launch {
            stickerRepository.delete(stickerId)
            onDeleted()
        }
    }

    fun toggleFavorite(sticker: Sticker, onUpdated: () -> Unit = {}) {
        viewModelScope.launch {
            stickerRepository.setFavorite(sticker.id, !sticker.isFavorite)
            onUpdated()
        }
    }

    fun toggleAudio(sticker: Sticker, volume: Float = 1f) {
        val path = sticker.audioPath ?: return
        if (_playingStickerId.value == sticker.id && player.state.value.isPlaying) {
            player.stop()
            _playingStickerId.value = null
            return
        }
        viewModelScope.launch {
            val pcm = withContext(Dispatchers.IO) {
                audioDecoder.decodeFile(File(path)).getOrNull()
            } ?: return@launch
            _playingStickerId.value = sticker.id
            player.play(viewModelScope, pcm, volume) {
                _playingStickerId.value = null
            }
        }
    }

    fun addToPackAndOpen(packId: String, stickerId: String, onReady: (String) -> Unit) {
        viewModelScope.launch {
            packRepository.addStickerToPack(packId, stickerId)
            onReady(packId)
        }
    }

    fun createPackWithStickerAndOpen(sticker: Sticker, onReady: (String) -> Unit) {
        viewModelScope.launch {
            val pack = packRepository.createPack(name = "${sticker.name} Pack", publisher = "Voice Sticker Studio")
            packRepository.addStickerToPack(pack.id, sticker.id)
            onReady(pack.id)
        }
    }

    fun addMultipleToPackAndOpen(packId: String, stickerIds: Set<String>, onReady: (String) -> Unit) {
        if (stickerIds.isEmpty()) return
        viewModelScope.launch {
            stickerIds.forEach { sid -> packRepository.addStickerToPack(packId, sid) }
            onReady(packId)
        }
    }

    fun createPackWithMultipleAndOpen(packName: String, stickerIds: Set<String>, onReady: (String) -> Unit) {
        if (stickerIds.isEmpty()) return
        viewModelScope.launch {
            val pack = packRepository.createPack(
                name = packName.trim().ifBlank { "My Custom Pack" },
                publisher = "Voice Sticker Studio"
            )
            stickerIds.forEach { sid -> packRepository.addStickerToPack(pack.id, sid) }
            onReady(pack.id)
        }
    }

    fun buildShareIntent(sticker: Sticker): Intent? {
        val file = File(sticker.whatsappWebpPath).takeIf { it.exists() }
            ?: File(sticker.previewPath).takeIf { it.exists() }
            ?: return null
        val mime = if (file.extension.equals("webp", true)) "image/webp" else "image/png"
        return exportManager.createShareFileIntent(file, mime)
    }

    override fun onCleared() {
        player.stop()
        super.onCleared()
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MyStickersScreen(
    viewModel: MyStickersViewModel,
    previewVolume: Float = 1f,
    onCreateNew: () -> Unit,
    onEditSticker: (String) -> Unit,
    onExportPack: (String) -> Unit = {}
) {
    val context = LocalContext.current
    val stickers by viewModel.stickers.collectAsStateWithLifecycle()
    val packs by viewModel.availablePacks.collectAsStateWithLifecycle()
    val query by viewModel.query.collectAsStateWithLifecycle()
    val selectedTag by viewModel.selectedTag.collectAsStateWithLifecycle()
    val availableTags by viewModel.availableTags.collectAsStateWithLifecycle()
    val filter by viewModel.filter.collectAsStateWithLifecycle()
    val sort by viewModel.sort.collectAsStateWithLifecycle()
    val playingId by viewModel.playingStickerId.collectAsStateWithLifecycle()
    val playState by viewModel.player.state.collectAsStateWithLifecycle()
    var shareTargetSticker by remember { mutableStateOf<Sticker?>(null) }
    var organizeMode by remember { mutableStateOf(false) }
    var selectedIds by remember { mutableStateOf(setOf<String>()) }
    var showBulkPackDialog by remember { mutableStateOf(false) }

    DisposableEffect(Unit) {
        onDispose { viewModel.player.stop() }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        StudioTopBar(
            title = if (organizeMode) "${selectedIds.size} Selected" else "My Stickers",
            subtitle = if (organizeMode) "Tap stickers to group into a pack" else "${stickers.size} stickers in library",
            actions = {
                if (organizeMode) {
                    IconButton(
                        onClick = {
                            organizeMode = false
                            selectedIds = emptySet()
                        },
                        modifier = Modifier.testTag("library_cancel_organize_button")
                    ) {
                        Icon(Icons.Rounded.Close, contentDescription = "Cancel organize mode")
                    }
                } else {
                    if (stickers.isNotEmpty()) {
                        IconButton(
                            onClick = { organizeMode = true },
                            modifier = Modifier.testTag("library_organize_button")
                        ) {
                            Icon(Icons.Rounded.Inventory2, contentDescription = "Organize into pack")
                        }
                    }
                    IconButton(
                        onClick = onCreateNew,
                        modifier = Modifier.testTag("library_add_button")
                    ) {
                        Icon(Icons.Rounded.Add, contentDescription = "Create voice sticker")
                    }
                }
            }
        )

        Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 820.dp),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                item {
                    OutlinedTextField(
                        value = query,
                        onValueChange = viewModel::setQuery,
                        placeholder = { Text("Search name, #tag, caption, or emoji...") },
                        leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                        singleLine = true,
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("library_search_input")
                    )
                }

                item {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        StickerFilter.entries.forEach { f ->
                            FilterChip(
                                selected = filter == f,
                                onClick = { viewModel.setFilter(f) },
                                label = { Text(f.label) }
                            )
                        }
                        Spacer(modifier = Modifier.width(6.dp))
                        StickerSort.entries.forEach { s ->
                            FilterChip(
                                selected = sort == s,
                                onClick = { viewModel.setSort(s) },
                                label = { Text("Sort: ${s.label}") }
                            )
                        }
                    }
                }

                if (availableTags.isNotEmpty()) {
                    item {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            availableTags.forEach { tag ->
                                FilterChip(
                                    selected = selectedTag.equals(tag, ignoreCase = true),
                                    onClick = { viewModel.setSelectedTag(tag) },
                                    label = { Text("#$tag") },
                                    modifier = Modifier.testTag("library_tag_filter_${tag.lowercase()}")
                                )
                            }
                        }
                    }
                }

                if (stickers.isEmpty()) {
                    item {
                        EmptyStudioCard(
                            title = if (query.isBlank()) "No stickers yet" else "No matching stickers",
                            message = if (query.isBlank()) {
                                "Create your first voice sticker with custom aspect ratios and up to 10 seconds of audio."
                            } else {
                                "Try a different search query or filter."
                            },
                            actionLabel = "Create Voice Sticker",
                            onAction = onCreateNew,
                            imageRes = if (query.isBlank()) R.drawable.img_empty_stickers else null
                        )
                    }
                } else {
                    items(stickers, key = { it.id }) { sticker ->
                        val isPlaying = playingId == sticker.id && playState.isPlaying
                        val isSelected = sticker.id in selectedIds
                        Surface(
                            shape = MaterialTheme.shapes.large,
                            color = if (organizeMode && isSelected) {
                                MaterialTheme.colorScheme.primaryContainer
                            } else {
                                MaterialTheme.colorScheme.surfaceContainer
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    if (organizeMode) {
                                        selectedIds = if (isSelected) selectedIds - sticker.id else selectedIds + sticker.id
                                    } else {
                                        onEditSticker(sticker.id)
                                    }
                                }
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                if (organizeMode) {
                                    Icon(
                                        imageVector = if (isSelected) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked,
                                        contentDescription = if (isSelected) "Selected" else "Not selected",
                                        tint = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(24.dp)
                                    )
                                }
                                Box(
                                    modifier = Modifier
                                        .size(76.dp)
                                        .clip(RoundedCornerShape(14.dp))
                                        .background(MaterialTheme.colorScheme.surfaceContainerLowest),
                                    contentAlignment = Alignment.Center
                                ) {
                                    AsyncImage(
                                        model = File(sticker.previewPath),
                                        contentDescription = sticker.name,
                                        contentScale = ContentScale.Fit,
                                        modifier = Modifier.fillMaxSize().padding(4.dp)
                                    )
                                }

                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Text(
                                        text = "${sticker.emojis.firstOrNull().orEmpty()} ${sticker.name}".trim(),
                                        style = MaterialTheme.typography.titleSmall,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    FlowRow(
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        verticalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        MetricBadge(
                                            label = sticker.aspectLabel,
                                            color = MaterialTheme.colorScheme.tertiary
                                        )
                                        if (sticker.hasAudio) {
                                            MetricBadge(
                                                label = TimeFormat.formatPrecise(sticker.audioDurationMs).substringAfter("00:"),
                                                color = MaterialTheme.colorScheme.primary
                                            )
                                        }
                                        StatusPill(status = sticker.exportStatus)
                                        sticker.tags.take(3).forEach { tag ->
                                            MetricBadge(
                                                label = "#$tag",
                                                color = MaterialTheme.colorScheme.secondary
                                            )
                                        }
                                    }
                                    Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                                        if (sticker.hasAudio) {
                                            IconButton(onClick = { viewModel.toggleAudio(sticker, previewVolume) }) {
                                                Icon(
                                                    if (isPlaying) Icons.Rounded.Stop else Icons.Rounded.PlayArrow,
                                                    contentDescription = "Preview audio",
                                                    tint = MaterialTheme.colorScheme.primary
                                                )
                                            }
                                        }
                                        IconButton(
                                            onClick = {
                                                viewModel.toggleFavorite(sticker) {
                                                    VoiceStickerWidgetProvider.refreshAllWidgets(context)
                                                }
                                            },
                                            modifier = Modifier.testTag("sticker_favorite_${sticker.id}")
                                        ) {
                                            Icon(
                                                imageVector = if (sticker.isFavorite) Icons.Rounded.Star else Icons.Rounded.StarBorder,
                                                contentDescription = if (sticker.isFavorite) "Remove from widget favorites" else "Add to widget favorites",
                                                tint = if (sticker.isFavorite) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                        IconButton(onClick = { onEditSticker(sticker.id) }) {
                                            Icon(Icons.Rounded.Edit, contentDescription = "Edit sticker")
                                        }
                                        IconButton(onClick = { viewModel.duplicate(sticker.id) }) {
                                            Icon(Icons.Rounded.ContentCopy, contentDescription = "Duplicate sticker")
                                        }
                                        IconButton(onClick = { shareTargetSticker = sticker }) {
                                            Icon(Icons.Rounded.Share, contentDescription = "Add to WhatsApp pack or share")
                                        }
                                        IconButton(onClick = {
                                            viewModel.delete(sticker.id) {
                                                VoiceStickerWidgetProvider.refreshAllWidgets(context)
                                            }
                                        }) {
                                            Icon(
                                                Icons.Rounded.Delete,
                                                contentDescription = "Delete sticker",
                                                tint = MaterialTheme.colorScheme.error
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        if (organizeMode) {
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                tonalElevation = 4.dp,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedButton(
                        onClick = {
                            selectedIds = if (selectedIds.size == stickers.size) emptySet() else stickers.map { it.id }.toSet()
                        },
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.height(48.dp)
                    ) {
                        Text(if (selectedIds.size == stickers.size) "Clear" else "Select All")
                    }
                    com.example.ui.components.StudioPrimaryButton(
                        label = "Pack ${selectedIds.size} Sticker(s)",
                        icon = Icons.Rounded.Inventory2,
                        enabled = selectedIds.isNotEmpty(),
                        onClick = { showBulkPackDialog = true },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("library_bulk_pack_button")
                    )
                }
            }
        }
    }

    if (showBulkPackDialog) {
        var newPackName by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showBulkPackDialog = false },
            title = { Text("Add ${selectedIds.size} Stickers to Pack") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "Organize your selected voice stickers into a custom pack before exporting to WhatsApp.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    packs.forEach { pack ->
                        Surface(
                            onClick = {
                                val ids = selectedIds
                                showBulkPackDialog = false
                                organizeMode = false
                                selectedIds = emptySet()
                                viewModel.addMultipleToPackAndOpen(pack.id, ids, onExportPack)
                            },
                            shape = MaterialTheme.shapes.small,
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("Add to: ${pack.name}", style = MaterialTheme.typography.titleSmall)
                                Text("${pack.stickerCount}/30", style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                    OutlinedTextField(
                        value = newPackName,
                        onValueChange = { newPackName = it.take(36) },
                        label = { Text("New Custom Pack Name") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedButton(
                        onClick = {
                            val ids = selectedIds
                            showBulkPackDialog = false
                            organizeMode = false
                            selectedIds = emptySet()
                            viewModel.createPackWithMultipleAndOpen(newPackName, ids, onExportPack)
                        },
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth().height(48.dp)
                    ) {
                        Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Create Pack & Export")
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showBulkPackDialog = false }) { Text("Close") }
            }
        )
    }

    shareTargetSticker?.let { target ->
        AlertDialog(
            onDismissRequest = { shareTargetSticker = null },
            title = { Text("Export as WhatsApp Sticker") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "WhatsApp only imports stickers through a Sticker Pack (3–30 stickers). Sending a single .webp file sends it as a photo.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    packs.forEach { pack ->
                        Surface(
                            onClick = {
                                shareTargetSticker = null
                                viewModel.addToPackAndOpen(pack.id, target.id, onExportPack)
                            },
                            shape = MaterialTheme.shapes.small,
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("Add to: ${pack.name}", style = MaterialTheme.typography.titleSmall)
                                Text("${pack.stickerCount}/30", style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                    OutlinedButton(
                        onClick = {
                            shareTargetSticker = null
                            viewModel.createPackWithStickerAndOpen(target, onExportPack)
                        },
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth().height(48.dp)
                    ) {
                        Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Create New Pack & Export")
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        shareTargetSticker = null
                        viewModel.buildShareIntent(target)?.let { intent ->
                            context.startActivity(Intent.createChooser(intent, "Share Image File"))
                        }
                    }
                ) { Text("Share Raw File") }
            },
            dismissButton = {
                TextButton(onClick = { shareTargetSticker = null }) { Text("Cancel") }
            }
        )
    }
}
