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
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import com.example.data.repository.StickerRepository
import com.example.domain.model.ExportStatus
import com.example.domain.model.Sticker
import com.example.ui.components.EmptyStudioCard
import com.example.ui.components.MetricBadge
import com.example.ui.components.StatusPill
import com.example.ui.components.StudioTopBar
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

enum class StickerFilter(val label: String) {
    ALL("All"),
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
    private val audioDecoder: AudioDecoder,
    private val exportManager: WhatsAppExportManager
) : ViewModel() {

    private val _query = MutableStateFlow("")
    val query: StateFlow<String> = _query.asStateFlow()

    private val _filter = MutableStateFlow(StickerFilter.ALL)
    val filter: StateFlow<StickerFilter> = _filter.asStateFlow()

    private val _sort = MutableStateFlow(StickerSort.NEWEST)
    val sort: StateFlow<StickerSort> = _sort.asStateFlow()

    val player = AudioPreviewPlayer()
    private val _playingStickerId = MutableStateFlow<String?>(null)
    val playingStickerId: StateFlow<String?> = _playingStickerId.asStateFlow()

    val stickers: StateFlow<List<Sticker>> = combine(
        stickerRepository.allStickers,
        _query,
        _filter,
        _sort
    ) { all, q, filter, sort ->
        val filtered = all.filter { s ->
            val matchesQuery = q.isBlank() || s.name.contains(q, ignoreCase = true) ||
                s.emojis.any { it.contains(q) }
            val matchesFilter = when (filter) {
                StickerFilter.ALL -> true
                StickerFilter.WITH_AUDIO -> s.hasAudio
                StickerFilter.READY -> s.exportStatus == ExportStatus.READY || s.exportStatus == ExportStatus.EXPORTED
                StickerFilter.DRAFT -> s.exportStatus == ExportStatus.DRAFT
            }
            matchesQuery && matchesFilter
        }
        when (sort) {
            StickerSort.NEWEST -> filtered.sortedByDescending { it.updatedAt }
            StickerSort.NAME -> filtered.sortedBy { it.name.lowercase() }
            StickerSort.DURATION -> filtered.sortedByDescending { it.audioDurationMs }
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    fun setQuery(value: String) { _query.value = value }
    fun setFilter(value: StickerFilter) { _filter.value = value }
    fun setSort(value: StickerSort) { _sort.value = value }

    fun duplicate(stickerId: String) {
        viewModelScope.launch { stickerRepository.duplicate(stickerId) }
    }

    fun delete(stickerId: String) {
        if (_playingStickerId.value == stickerId) {
            player.stop()
            _playingStickerId.value = null
        }
        viewModelScope.launch { stickerRepository.delete(stickerId) }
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
    onEditSticker: (String) -> Unit
) {
    val context = LocalContext.current
    val stickers by viewModel.stickers.collectAsStateWithLifecycle()
    val query by viewModel.query.collectAsStateWithLifecycle()
    val filter by viewModel.filter.collectAsStateWithLifecycle()
    val sort by viewModel.sort.collectAsStateWithLifecycle()
    val playingId by viewModel.playingStickerId.collectAsStateWithLifecycle()
    val playState by viewModel.player.state.collectAsStateWithLifecycle()

    DisposableEffect(Unit) {
        onDispose { viewModel.player.stop() }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        StudioTopBar(
            title = "My Stickers",
            subtitle = "${stickers.size} stickers in library",
            actions = {
                IconButton(
                    onClick = onCreateNew,
                    modifier = Modifier.testTag("library_add_button")
                ) {
                    Icon(Icons.Rounded.Add, contentDescription = "Create voice sticker")
                }
            }
        )

        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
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
                        placeholder = { Text("Search stickers or emojis...") },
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
                        Surface(
                            shape = MaterialTheme.shapes.large,
                            color = MaterialTheme.colorScheme.surfaceContainer,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onEditSticker(sticker.id) }
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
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
                                        IconButton(onClick = { onEditSticker(sticker.id) }) {
                                            Icon(Icons.Rounded.Edit, contentDescription = "Edit sticker")
                                        }
                                        IconButton(onClick = { viewModel.duplicate(sticker.id) }) {
                                            Icon(Icons.Rounded.ContentCopy, contentDescription = "Duplicate sticker")
                                        }
                                        IconButton(onClick = {
                                            viewModel.buildShareIntent(sticker)?.let { intent ->
                                                context.startActivity(Intent.createChooser(intent, "Share Sticker File"))
                                            }
                                        }) {
                                            Icon(Icons.Rounded.Share, contentDescription = "Share sticker file")
                                        }
                                        IconButton(onClick = { viewModel.delete(sticker.id) }) {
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
    }
}
