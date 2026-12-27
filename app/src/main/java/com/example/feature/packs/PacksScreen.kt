package com.example.feature.packs

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Inventory2
import androidx.compose.material.icons.rounded.RemoveCircleOutline
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import coil.compose.AsyncImage
import com.example.R
import com.example.core.common.TimeFormat
import com.example.core.whatsapp.WhatsAppSpec
import com.example.data.preferences.SettingsStore
import com.example.data.repository.PackRepository
import com.example.data.repository.StickerRepository
import com.example.domain.model.Sticker
import com.example.domain.model.StickerPack
import com.example.ui.components.EmptyStudioCard
import com.example.ui.components.MetricBadge
import com.example.ui.components.StatusPill
import com.example.ui.components.StudioPrimaryButton
import com.example.ui.components.StudioTopBar
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.io.File

class PacksViewModel(
    private val packRepository: PackRepository,
    private val stickerRepository: StickerRepository,
    private val settingsStore: SettingsStore
) : ViewModel() {

    val packs: StateFlow<List<StickerPack>> = packRepository.allPacks
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val allStickers: StateFlow<List<Sticker>> = stickerRepository.allStickers
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    fun observePack(packId: String): Flow<StickerPack?> = packRepository.observePackDetail(packId)

    fun createPack(name: String, publisher: String) {
        viewModelScope.launch {
            val defaultPub = settingsStore.settingsFlow.first().defaultPublisher
            packRepository.createPack(name, publisher.ifBlank { defaultPub })
        }
    }

    fun renamePack(packId: String, name: String, publisher: String) {
        viewModelScope.launch {
            packRepository.renamePack(packId, name, publisher)
        }
    }

    fun duplicatePack(packId: String) {
        viewModelScope.launch { packRepository.duplicatePack(packId) }
    }

    fun deletePack(packId: String) {
        viewModelScope.launch { packRepository.deletePack(packId) }
    }

    fun addSticker(packId: String, stickerId: String) {
        viewModelScope.launch { packRepository.addStickerToPack(packId, stickerId) }
    }

    fun removeSticker(packId: String, stickerId: String) {
        viewModelScope.launch { packRepository.removeStickerFromPack(packId, stickerId) }
    }

    fun moveSticker(pack: StickerPack, fromIndex: Int, toIndex: Int) {
        if (toIndex !in pack.stickers.indices || fromIndex == toIndex) return
        val ids = pack.stickers.map { it.id }.toMutableList()
        val item = ids.removeAt(fromIndex)
        ids.add(toIndex, item)
        viewModelScope.launch { packRepository.reorderStickers(pack.id, ids) }
    }
}

@Composable
fun PacksScreen(
    viewModel: PacksViewModel,
    onOpenPack: (String) -> Unit,
    onExportPack: (String) -> Unit
) {
    val packs by viewModel.packs.collectAsStateWithLifecycle()
    var showCreateDialog by remember { mutableStateOf(false) }
    var editingPack by remember { mutableStateOf<StickerPack?>(null) }

    Scaffold(
        floatingActionButton = {
            FloatingActionButton(
                onClick = { showCreateDialog = true },
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
                modifier = Modifier.testTag("packs_create_fab")
            ) {
                Icon(Icons.Rounded.Add, contentDescription = "Create sticker pack")
            }
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            StudioTopBar(
                title = "Sticker Packs",
                subtitle = "${packs.size} packs • 3–30 stickers required for WhatsApp"
            )
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxSize()
                        .widthIn(max = 820.dp),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    if (packs.isEmpty()) {
                        item {
                            EmptyStudioCard(
                                title = "Create your first pack",
                                message = "Organize 3 to 30 voice stickers into a WhatsApp pack with your author name and tray icon.",
                                icon = Icons.Rounded.Inventory2,
                                actionLabel = "New Sticker Pack",
                                onAction = { showCreateDialog = true }
                            )
                        }
                    } else {
                        items(packs, key = { it.id }) { pack ->
                            Surface(
                                shape = MaterialTheme.shapes.large,
                                color = MaterialTheme.colorScheme.surfaceContainer,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onOpenPack(pack.id) }
                            ) {
                                Row(
                                    modifier = Modifier.padding(14.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    val previewFallback = if (LocalInspectionMode.current) {
                                        painterResource(R.drawable.img_pack_default)
                                    } else null
                                    AsyncImage(
                                        model = pack.trayIconPath?.let { File(it) } ?: R.drawable.img_pack_default,
                                        contentDescription = pack.name,
                                        placeholder = previewFallback,
                                        error = previewFallback,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier
                                            .size(64.dp)
                                            .clip(RoundedCornerShape(14.dp))
                                            .background(MaterialTheme.colorScheme.surfaceContainerLowest)
                                    )
                                    Column(
                                        modifier = Modifier.weight(1f),
                                        verticalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Text(
                                            text = pack.name,
                                            style = MaterialTheme.typography.titleMedium,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = "By ${pack.publisher}",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                            val validCount = pack.stickerCount in WhatsAppSpec.MIN_STICKERS_PER_PACK..WhatsAppSpec.MAX_STICKERS_PER_PACK
                                            MetricBadge(
                                                label = "${pack.stickerCount}/30",
                                                color = if (validCount) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.secondary
                                            )
                                            StatusPill(status = pack.exportStatus)
                                        }
                                    }
                                    Column {
                                        IconButton(onClick = { onExportPack(pack.id) }) {
                                            Icon(
                                                Icons.Rounded.Share,
                                                contentDescription = "Export pack",
                                                tint = MaterialTheme.colorScheme.primary
                                            )
                                        }
                                        IconButton(onClick = { editingPack = pack }) {
                                            Icon(Icons.Rounded.Edit, contentDescription = "Rename pack")
                                        }
                                    }
                                }
                            }
                        }
                    }
                    item { Spacer(modifier = Modifier.height(64.dp)) }
                }
            }
        }
    }

    if (showCreateDialog) {
        PackMetadataDialog(
            title = "New Sticker Pack",
            initialName = "",
            initialPublisher = "Voice Sticker Studio",
            onConfirm = { name, pub ->
                viewModel.createPack(name, pub)
                showCreateDialog = false
            },
            onDismiss = { showCreateDialog = false }
        )
    }

    editingPack?.let { pack ->
        PackMetadataDialog(
            title = "Edit Pack Details",
            initialName = pack.name,
            initialPublisher = pack.publisher,
            onConfirm = { name, pub ->
                viewModel.renamePack(pack.id, name, pub)
                editingPack = null
            },
            onDismiss = { editingPack = null },
            onDuplicate = {
                viewModel.duplicatePack(pack.id)
                editingPack = null
            },
            onDelete = {
                viewModel.deletePack(pack.id)
                editingPack = null
            }
        )
    }
}

@Composable
fun PackDetailScreen(
    packId: String,
    viewModel: PacksViewModel,
    onExportPack: (String) -> Unit,
    onEditSticker: (String) -> Unit,
    onBack: () -> Unit
) {
    BackHandler(onBack = onBack)
    val pack by remember(packId) { viewModel.observePack(packId) }.collectAsStateWithLifecycle(initialValue = null)
    val allStickers by viewModel.allStickers.collectAsStateWithLifecycle()
    var showAddDialog by remember { mutableStateOf(false) }

    Column(modifier = Modifier.fillMaxSize()) {
        StudioTopBar(
            title = pack?.name ?: "Sticker Pack",
            subtitle = pack?.let { "${it.stickerCount}/30 stickers • By ${it.publisher}" },
            onBack = onBack,
            actions = {
                IconButton(onClick = { showAddDialog = true }) {
                    Icon(Icons.Rounded.Add, contentDescription = "Add sticker to pack")
                }
            }
        )
        val currentPack = pack
        if (currentPack == null) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("Pack not found.", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            return@Column
        }
        Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 820.dp),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (currentPack.stickerCount < WhatsAppSpec.MIN_STICKERS_PER_PACK) {
                    item {
                        Surface(
                            shape = MaterialTheme.shapes.medium,
                            color = MaterialTheme.colorScheme.secondaryContainer
                        ) {
                            Text(
                                text = "Add ${WhatsAppSpec.MIN_STICKERS_PER_PACK - currentPack.stickerCount} more sticker(s) to meet WhatsApp's 3-sticker minimum.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.fillMaxWidth().padding(12.dp)
                            )
                        }
                    }
                }
                if (currentPack.stickers.isEmpty()) {
                    item {
                        EmptyStudioCard(
                            title = "Pack is empty",
                            message = "Add stickers from your library to prepare this pack for WhatsApp export.",
                            actionLabel = "Add Stickers",
                            onAction = { showAddDialog = true }
                        )
                    }
                } else {
                    itemsIndexed(currentPack.stickers, key = { _, s -> s.id }) { idx, sticker ->
                        Surface(
                            shape = MaterialTheme.shapes.medium,
                            color = MaterialTheme.colorScheme.surfaceContainer,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onEditSticker(sticker.id) }
                        ) {
                            Row(
                                modifier = Modifier.padding(10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                AsyncImage(
                                    model = File(sticker.previewPath),
                                    contentDescription = sticker.name,
                                    contentScale = ContentScale.Fit,
                                    modifier = Modifier
                                        .size(56.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(MaterialTheme.colorScheme.surfaceContainerLowest)
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(sticker.name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(
                                        text = "${sticker.aspectLabel} • " +
                                            if (sticker.hasAudio) TimeFormat.formatPrecise(sticker.audioDurationMs) else "No audio",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                IconButton(
                                    onClick = { viewModel.moveSticker(currentPack, idx, idx - 1) },
                                    enabled = idx > 0
                                ) {
                                    Icon(Icons.Rounded.ArrowUpward, contentDescription = "Move up")
                                }
                                IconButton(
                                    onClick = { viewModel.moveSticker(currentPack, idx, idx + 1) },
                                    enabled = idx < currentPack.stickers.lastIndex
                                ) {
                                    Icon(Icons.Rounded.ArrowDownward, contentDescription = "Move down")
                                }
                                IconButton(onClick = { viewModel.removeSticker(currentPack.id, sticker.id) }) {
                                    Icon(
                                        Icons.Rounded.RemoveCircleOutline,
                                        contentDescription = "Remove from pack",
                                        tint = MaterialTheme.colorScheme.error
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
        Surface(
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            tonalElevation = 4.dp
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedButton(
                    onClick = { showAddDialog = true },
                    modifier = Modifier.weight(1f).height(52.dp),
                    shape = RoundedCornerShape(16.dp)
                ) {
                    Icon(Icons.Rounded.Add, contentDescription = null)
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Add")
                }
                StudioPrimaryButton(
                    label = "Validate & Export",
                    icon = Icons.Rounded.Share,
                    onClick = { onExportPack(currentPack.id) },
                    modifier = Modifier.weight(1.4f)
                )
            }
        }
    }

    if (showAddDialog) {
        val dialogPack = pack
        if (dialogPack != null) {
            val currentIds = dialogPack.stickers.map { it.id }.toSet()
            val candidates = allStickers.filter { it.id !in currentIds }
            AlertDialog(
                onDismissRequest = { showAddDialog = false },
                title = { Text("Add Sticker to Pack") },
                text = {
                    if (candidates.isEmpty()) {
                        Text("All created stickers are already in this pack (or create a new sticker first).")
                    } else {
                        LazyColumn(modifier = Modifier.height(280.dp)) {
                            items(candidates, key = { it.id }) { s ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable {
                                            viewModel.addSticker(dialogPack.id, s.id)
                                            showAddDialog = false
                                        }
                                        .padding(vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    AsyncImage(
                                        model = File(s.previewPath),
                                        contentDescription = s.name,
                                        modifier = Modifier.size(40.dp).clip(RoundedCornerShape(8.dp))
                                    )
                                    Text(s.name, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                                    if (s.hasAudio) {
                                        MetricBadge(label = "AUDIO", color = MaterialTheme.colorScheme.primary)
                                    }
                                }
                            }
                        }
                    }
                },
                confirmButton = {
                    TextButton(onClick = { showAddDialog = false }) { Text("Close") }
                }
            )
        }
    }
}

@Composable
private fun PackMetadataDialog(
    title: String,
    initialName: String,
    initialPublisher: String,
    onConfirm: (String, String) -> Unit,
    onDismiss: () -> Unit,
    onDuplicate: (() -> Unit)? = null,
    onDelete: (() -> Unit)? = null
) {
    var name by remember { mutableStateOf(initialName) }
    var publisher by remember { mutableStateOf(initialPublisher) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it.take(40) },
                    label = { Text("Pack Name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = publisher,
                    onValueChange = { publisher = it.take(40) },
                    label = { Text("Author / Publisher") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                if (onDuplicate != null || onDelete != null) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (onDuplicate != null) {
                            OutlinedButton(onClick = onDuplicate) {
                                Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Duplicate")
                            }
                        }
                        if (onDelete != null) {
                            OutlinedButton(onClick = onDelete) {
                                Icon(Icons.Rounded.Delete, contentDescription = null, modifier = Modifier.size(16.dp), tint = MaterialTheme.colorScheme.error)
                                Spacer(Modifier.width(4.dp))
                                Text("Delete", color = MaterialTheme.colorScheme.error)
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(name.ifBlank { "My Voice Pack" }, publisher) }
            ) { Text("Save") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}
