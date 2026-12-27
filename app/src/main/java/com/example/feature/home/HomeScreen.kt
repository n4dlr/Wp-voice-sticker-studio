package com.example.feature.home

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.Inventory2
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Verified
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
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
import com.example.data.repository.AudioRepository
import com.example.data.repository.PackRepository
import com.example.data.repository.StickerRepository
import com.example.domain.model.Sticker
import com.example.ui.components.EmptyStudioCard
import com.example.ui.components.MetricBadge
import com.example.ui.components.SectionHeader
import com.example.ui.components.StudioPrimaryButton
import com.example.ui.theme.MonoBadgeStyle
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import java.io.File

data class HomeUiState(
    val stickerCount: Int = 0,
    val packCount: Int = 0,
    val audioCount: Int = 0,
    val recentStickers: List<Sticker> = emptyList()
)

class HomeViewModel(
    stickerRepository: StickerRepository,
    packRepository: PackRepository,
    audioRepository: AudioRepository
) : ViewModel() {
    val uiState: StateFlow<HomeUiState> = combine(
        stickerRepository.stickerCount,
        packRepository.allPacks,
        audioRepository.clipCount,
        stickerRepository.observeRecent(8)
    ) { stkCount, packs, audCount, recents ->
        HomeUiState(
            stickerCount = stkCount,
            packCount = packs.size,
            audioCount = audCount,
            recentStickers = recents
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), HomeUiState())
}

@Composable
fun HomeScreen(
    viewModel: HomeViewModel,
    onCreateSticker: () -> Unit,
    onOpenSticker: (String) -> Unit,
    onNavigateLibrary: () -> Unit,
    onNavigatePacks: () -> Unit,
    onNavigateAudio: () -> Unit,
    onNavigateExport: () -> Unit,
    onNavigateSettings: () -> Unit
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()

    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 820.dp),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            // App Header
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column {
                        Text(
                            text = "Voice Sticker Studio",
                            style = MaterialTheme.typography.headlineLarge,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "Offline audio-sticker lab • WhatsApp Ready",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    IconButton(
                        onClick = onNavigateSettings,
                        modifier = Modifier.testTag("home_settings_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Settings,
                            contentDescription = "Settings",
                            tint = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }

            // Hero Create Card with generated studio banner
            item {
                AnimatedVisibility(visible = true, enter = fadeIn() + slideInVertically { it / 6 }) {
                    val previewPainter = if (LocalInspectionMode.current) {
                        painterResource(R.drawable.img_hero_studio)
                    } else null
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(26.dp))
                            .border(
                                1.dp,
                                MaterialTheme.colorScheme.primary.copy(alpha = 0.25f),
                                RoundedCornerShape(26.dp)
                            )
                            .clickable(onClick = onCreateSticker)
                            .testTag("create_voice_sticker_hero")
                    ) {
                        AsyncImage(
                            model = R.drawable.img_hero_studio,
                            contentDescription = "Voice Sticker Studio creative banner",
                            placeholder = previewPainter,
                            error = previewPainter,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(206.dp)
                        )
                        Box(
                            modifier = Modifier
                                .matchParentSize()
                                .background(
                                    Brush.horizontalGradient(
                                        colors = listOf(
                                            Color(0xE8090C10),
                                            Color(0xB80E1116),
                                            Color(0x330E1116)
                                        )
                                    )
                                )
                        )
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(20.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                modifier = Modifier
                                    .clip(RoundedCornerShape(50))
                                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.18f))
                                    .padding(horizontal = 10.dp, vertical = 4.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Verified,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(14.dp)
                                )
                                Text(
                                    text = "SOUND STICKERS • MAX 10.00s",
                                    style = MonoBadgeStyle,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                            Text(
                                text = "Create Voice Sticker",
                                style = MaterialTheme.typography.headlineMedium,
                                color = Color.White
                            )
                            Text(
                                text = "Combine photos, GIFs, or video frames with custom ratios and crisp 10s voice clips.",
                                style = MaterialTheme.typography.bodySmall,
                                color = Color.White.copy(alpha = 0.80f),
                                modifier = Modifier.fillMaxWidth(0.76f)
                            )
                            Spacer(modifier = Modifier.height(2.dp))
                            StudioPrimaryButton(
                                label = "New Voice Sticker",
                                icon = Icons.Rounded.Add,
                                onClick = onCreateSticker,
                                modifier = Modifier.testTag("home_create_button")
                            )
                        }
                    }
                }
            }

            // Live Studio Stats Row
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    StatTile(
                        label = "Stickers",
                        count = state.stickerCount,
                        accent = MaterialTheme.colorScheme.primary,
                        onClick = onNavigateLibrary,
                        modifier = Modifier.weight(1f)
                    )
                    StatTile(
                        label = "Packs",
                        count = state.packCount,
                        accent = MaterialTheme.colorScheme.tertiary,
                        onClick = onNavigatePacks,
                        modifier = Modifier.weight(1f)
                    )
                    StatTile(
                        label = "Audio Clips",
                        count = state.audioCount,
                        accent = MaterialTheme.colorScheme.secondary,
                        onClick = onNavigateAudio,
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            // Quick Studio Modules (All 7 requested home sections accessible)
            item {
                SectionHeader(title = "Studio Tools")
                Spacer(modifier = Modifier.height(10.dp))
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        QuickModuleCard(
                            title = "My Stickers",
                            subtitle = "Search, edit & sort",
                            icon = Icons.Rounded.GridView,
                            accent = MaterialTheme.colorScheme.primary,
                            onClick = onNavigateLibrary,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("home_nav_stickers")
                        )
                        QuickModuleCard(
                            title = "Sticker Packs",
                            subtitle = "3–30 per WA pack",
                            icon = Icons.Rounded.Inventory2,
                            accent = MaterialTheme.colorScheme.tertiary,
                            onClick = onNavigatePacks,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("home_nav_packs")
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        QuickModuleCard(
                            title = "Audio Library",
                            subtitle = "Record, trim & fade",
                            icon = Icons.Rounded.GraphicEq,
                            accent = MaterialTheme.colorScheme.secondary,
                            onClick = onNavigateAudio,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("home_nav_audio")
                        )
                        QuickModuleCard(
                            title = "Import / Export",
                            subtitle = "WhatsApp & ZIP check",
                            icon = Icons.Rounded.Share,
                            accent = MaterialTheme.colorScheme.primary,
                            onClick = onNavigateExport,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("home_nav_export")
                        )
                    }
                }
            }

            // Recently Created
            item {
                SectionHeader(
                    title = "Recently Created",
                    actionLabel = if (state.recentStickers.isNotEmpty()) "See All" else null,
                    onAction = if (state.recentStickers.isNotEmpty()) onNavigateLibrary else null
                )
            }

            if (state.recentStickers.isEmpty()) {
                item {
                    EmptyStudioCard(
                        title = "Your sticker bench is ready",
                        message = "Tap Create Voice Sticker to pick an image, record up to 10 seconds of audio, and craft your first WhatsApp Sound Sticker.",
                        actionLabel = "Start Creating",
                        onAction = onCreateSticker,
                        imageRes = R.drawable.img_empty_stickers
                    )
                }
            } else {
                item {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        items(state.recentStickers, key = { it.id }) { sticker ->
                            RecentStickerCard(
                                sticker = sticker,
                                onClick = { onOpenSticker(sticker.id) }
                            )
                        }
                    }
                }
            }

            // Verified Compatibility Notice Banner
            item {
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(onClick = onNavigateExport)
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(40.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.tertiary.copy(alpha = 0.16f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Mic,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.tertiary
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "100% On-Device Privacy & Official API",
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = "Exports via WhatsApp StickerContentProvider (512×512 WebP + .opus/.m4a sound ≤ 256 KB).",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
                Spacer(modifier = Modifier.height(12.dp))
            }
        }
    }
}

@Composable
private fun StatTile(
    label: String,
    count: Int,
    accent: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        onClick = onClick,
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = count.toString(),
                style = MaterialTheme.typography.headlineMedium,
                color = accent
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun QuickModuleCard(
    title: String,
    subtitle: String,
    icon: ImageVector,
    accent: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        onClick = onClick,
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainer,
        tonalElevation = 1.dp,
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(accent.copy(alpha = 0.14f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = title,
                    tint = accent,
                    modifier = Modifier.size(22.dp)
                )
            }
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun RecentStickerCard(
    sticker: Sticker,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier.width(142.dp)
    ) {
        Column(
            modifier = Modifier.padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(1f)
                    .clip(RoundedCornerShape(14.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerLowest),
                contentAlignment = Alignment.Center
            ) {
                AsyncImage(
                    model = File(sticker.previewPath),
                    contentDescription = sticker.name,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize().padding(6.dp)
                )
                if (sticker.hasAudio) {
                    Row(
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(6.dp)
                            .clip(RoundedCornerShape(50))
                            .background(MaterialTheme.colorScheme.primary)
                            .padding(horizontal = 6.dp, vertical = 3.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.VolumeUp,
                            contentDescription = "Has audio",
                            tint = MaterialTheme.colorScheme.onPrimary,
                            modifier = Modifier.size(11.dp)
                        )
                        Text(
                            text = TimeFormat.formatPrecise(sticker.audioDurationMs).substringAfter("00:"),
                            style = MonoBadgeStyle,
                            color = MaterialTheme.colorScheme.onPrimary
                        )
                    }
                }
            }
            Text(
                text = sticker.name,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            MetricBadge(
                label = sticker.aspectLabel,
                color = MaterialTheme.colorScheme.tertiary
            )
        }
    }
}
