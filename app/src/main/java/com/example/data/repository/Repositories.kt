package com.example.data.repository

import com.example.core.storage.MediaStorageManager
import com.example.data.database.AudioClipDao
import com.example.data.database.AudioClipEntity
import com.example.data.database.PackStickerCrossRef
import com.example.data.database.StickerDao
import com.example.data.database.StickerEntity
import com.example.data.database.StickerPackDao
import com.example.data.database.StickerPackEntity
import com.example.domain.model.AudioClip
import com.example.domain.model.ExportStatus
import com.example.domain.model.Sticker
import com.example.domain.model.StickerPack
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import java.util.UUID

class StickerRepository(
    private val stickerDao: StickerDao,
    private val packDao: StickerPackDao,
    private val storage: MediaStorageManager,
    private val audioClipDao: AudioClipDao? = null
) {
    val allStickers: Flow<List<Sticker>> =
        stickerDao.observeAll().map { list -> list.map { it.toDomain() } }

    fun observeRecent(limit: Int = 8): Flow<List<Sticker>> =
        stickerDao.observeRecent(limit).map { list -> list.map { it.toDomain() } }

    val stickerCount: Flow<Int> = stickerDao.observeCount()

    suspend fun getById(id: String): Sticker? = stickerDao.getById(id)?.toDomain()

    suspend fun save(sticker: Sticker) {
        stickerDao.upsert(StickerEntity.fromDomain(sticker))
        val now = System.currentTimeMillis()
        packDao.getPackIdsForSticker(sticker.id).forEach { packId ->
            packDao.getById(packId)?.let { existing ->
                packDao.update(
                    existing.copy(
                        imageDataVersion = existing.imageDataVersion + 1,
                        updatedAt = now
                    )
                )
            }
        }
    }

    suspend fun duplicate(stickerId: String): Sticker? {
        val orig = stickerDao.getById(stickerId)?.toDomain() ?: return null
        val now = System.currentTimeMillis()
        val newId = "stk_${UUID.randomUUID().toString().replace("-", "").take(10)}"
        val copySource = storage.duplicateFile(orig.sourceImagePath, storage.stickersDir, "src") ?: orig.sourceImagePath
        val copyPreview = storage.duplicateFile(orig.previewPath, storage.stickersDir, "prev") ?: orig.previewPath
        val copyWebp = storage.duplicateFile(orig.whatsappWebpPath, storage.stickersDir, "wa") ?: orig.whatsappWebpPath
        val copyAudio = orig.audioPath?.let { storage.duplicateFile(it, storage.audioDir, "aud") }

        val duplicated = orig.copy(
            id = newId,
            name = "${orig.name} Copy",
            sourceImagePath = copySource,
            previewPath = copyPreview,
            whatsappWebpPath = copyWebp,
            audioPath = copyAudio,
            exportStatus = ExportStatus.READY,
            createdAt = now,
            updatedAt = now
        )
        save(duplicated)
        return duplicated
    }

    suspend fun delete(stickerId: String) {
        val existing = stickerDao.getById(stickerId) ?: return
        val affectedPackIds = packDao.getPackIdsForSticker(stickerId)
        stickerDao.deleteById(stickerId)
        val now = System.currentTimeMillis()
        affectedPackIds.forEach { packId ->
            packDao.getById(packId)?.let { pack ->
                packDao.update(
                    pack.copy(
                        imageDataVersion = pack.imageDataVersion + 1,
                        updatedAt = now
                    )
                )
            }
        }
        val imagePaths = listOf(existing.previewPath, existing.whatsappWebpPath, existing.sourceImagePath)
            .filter { it.isNotBlank() }
            .distinct()
        for (path in imagePaths) {
            if (stickerDao.countReferencingImagePath(path) == 0) {
                storage.deleteQuietly(path)
            }
        }
        val audioPath = existing.audioPath
        if (!audioPath.isNullOrBlank()) {
            val stillUsedBySticker = stickerDao.countReferencingAudioPath(audioPath) > 0
            val stillUsedByClip = (audioClipDao?.countByFilePath(audioPath) ?: 0) > 0
            if (!stillUsedBySticker && !stillUsedByClip) {
                storage.deleteQuietly(audioPath)
            }
        }
    }

    suspend fun updateExportStatus(stickerId: String, status: ExportStatus) {
        stickerDao.updateStatus(stickerId, status.name, System.currentTimeMillis())
    }

    suspend fun setFavorite(stickerId: String, favorite: Boolean) {
        stickerDao.setFavorite(stickerId, favorite, System.currentTimeMillis())
    }

    suspend fun getTopWidgetStickers(limit: Int = 4): List<Sticker> =
        stickerDao.getTopWidgetStickers(limit).map { it.toDomain() }

    suspend fun getPackIdsForSticker(stickerId: String): List<String> =
        packDao.getPackIdsForSticker(stickerId)
}

class PackRepository(
    private val packDao: StickerPackDao,
    private val stickerDao: StickerDao
) {
    val allPacks: Flow<List<StickerPack>> = combine(
        packDao.observeAll(),
        packDao.observeAllCrossRefs(),
        stickerDao.observeAll()
    ) { packs, refs, stickers ->
        val stickerMap = stickers.associate { it.id to it.toDomain() }
        val refsByPack = refs.groupBy { it.packId }
        packs.map { entity ->
            val orderedStickers = refsByPack[entity.id]
                .orEmpty()
                .sortedBy { it.sortOrder }
                .mapNotNull { stickerMap[it.stickerId] }
            entity.toDomain(
                stickerCount = orderedStickers.size,
                stickers = orderedStickers
            )
        }
    }

    fun observePackDetail(packId: String): Flow<StickerPack?> = combine(
        packDao.observeById(packId),
        packDao.observeStickersInPack(packId)
    ) { packEntity, stickerEntities ->
        packEntity?.toDomain(
            stickerCount = stickerEntities.size,
            stickers = stickerEntities.map { it.toDomain() }
        )
    }

    suspend fun getPackWithStickers(packId: String): StickerPack? {
        val entity = packDao.getById(packId) ?: return null
        val stickers = packDao.getStickersInPack(packId).map { it.toDomain() }
        return entity.toDomain(stickerCount = stickers.size, stickers = stickers)
    }

    suspend fun createPack(name: String, publisher: String, isAnimated: Boolean = false): StickerPack {
        val now = System.currentTimeMillis()
        val id = "pack_${UUID.randomUUID().toString().replace("-", "").take(10)}"
        val entity = StickerPackEntity(
            id = id,
            name = name.trim().ifBlank { "Untitled Pack" },
            publisher = publisher.trim().ifBlank { "Voice Sticker Studio" },
            trayIconPath = null,
            isAnimated = isAnimated,
            imageDataVersion = 1,
            exportStatus = ExportStatus.DRAFT.name,
            createdAt = now,
            updatedAt = now
        )
        packDao.upsert(entity)
        return entity.toDomain()
    }

    suspend fun renamePack(packId: String, newName: String, newPublisher: String) {
        val existing = packDao.getById(packId) ?: return
        packDao.update(
            existing.copy(
                name = newName.trim().ifBlank { existing.name },
                publisher = newPublisher.trim().ifBlank { existing.publisher },
                updatedAt = System.currentTimeMillis()
            )
        )
    }

    suspend fun addStickerToPack(packId: String, stickerId: String) {
        val existing = packDao.getById(packId) ?: return
        val maxOrder = packDao.getMaxSortOrder(packId)
        packDao.insertCrossRef(PackStickerCrossRef(packId, stickerId, maxOrder + 1))
        val sticker = stickerDao.getById(stickerId)
        packDao.update(
            existing.copy(
                trayIconPath = existing.trayIconPath ?: sticker?.whatsappWebpPath ?: sticker?.previewPath,
                imageDataVersion = existing.imageDataVersion + 1,
                updatedAt = System.currentTimeMillis()
            )
        )
    }

    suspend fun removeStickerFromPack(packId: String, stickerId: String) {
        packDao.removeStickerFromPack(packId, stickerId)
        val existing = packDao.getById(packId) ?: return
        packDao.update(
            existing.copy(
                imageDataVersion = existing.imageDataVersion + 1,
                updatedAt = System.currentTimeMillis()
            )
        )
    }

    suspend fun reorderStickers(packId: String, orderedStickerIds: List<String>) {
        packDao.replacePackRefs(packId, orderedStickerIds)
        val existing = packDao.getById(packId) ?: return
        packDao.update(
            existing.copy(
                imageDataVersion = existing.imageDataVersion + 1,
                updatedAt = System.currentTimeMillis()
            )
        )
    }

    suspend fun setTrayIconPath(packId: String, trayIconPath: String) {
        packDao.updateTrayIconPath(packId, trayIconPath, System.currentTimeMillis())
    }

    suspend fun duplicatePack(packId: String): StickerPack? {
        val orig = packDao.getById(packId) ?: return null
        val stickers = packDao.getStickersInPack(packId)
        val now = System.currentTimeMillis()
        val newId = "pack_${UUID.randomUUID().toString().replace("-", "").take(10)}"
        val copy = orig.copy(
            id = newId,
            name = "${orig.name} Copy",
            imageDataVersion = 1,
            exportStatus = ExportStatus.DRAFT.name,
            createdAt = now,
            updatedAt = now
        )
        packDao.upsert(copy)
        stickers.forEachIndexed { idx, s ->
            packDao.insertCrossRef(PackStickerCrossRef(newId, s.id, idx))
        }
        return copy.toDomain(stickers.size, stickers.map { it.toDomain() })
    }

    suspend fun deletePack(packId: String) {
        packDao.deleteById(packId)
    }

    suspend fun markExportStatus(packId: String, status: ExportStatus) {
        packDao.updateExportStatus(packId, status.name, System.currentTimeMillis())
    }

    suspend fun bumpImageDataVersion(packId: String): Int {
        val existing = packDao.getById(packId) ?: return 1
        val next = existing.imageDataVersion + 1
        packDao.update(
            existing.copy(
                imageDataVersion = next,
                updatedAt = System.currentTimeMillis()
            )
        )
        return next
    }

    suspend fun padPackToMinimumStickers(
        packId: String,
        stickerRepository: StickerRepository,
        minCount: Int = 3
    ): Int {
        val existing = packDao.getById(packId) ?: return 0
        val current = packDao.getStickersInPack(packId)
        if (current.isEmpty() || current.size >= minCount) return current.size
        var added = 0
        var sourceIndex = 0
        while (current.size + added < minCount) {
            val source = current[sourceIndex % current.size]
            val copy = stickerRepository.duplicate(source.id) ?: break
            addStickerToPack(existing.id, copy.id)
            added++
            sourceIndex++
        }
        return current.size + added
    }
}

class AudioRepository(
    private val audioClipDao: AudioClipDao,
    private val storage: MediaStorageManager,
    private val stickerDao: StickerDao? = null
) {
    val allClips: Flow<List<AudioClip>> =
        audioClipDao.observeAll().map { list -> list.map { it.toDomain() } }

    val clipCount: Flow<Int> = audioClipDao.observeCount()

    suspend fun getById(id: String): AudioClip? = audioClipDao.getById(id)?.toDomain()

    suspend fun save(clip: AudioClip) {
        audioClipDao.upsert(AudioClipEntity.fromDomain(clip))
    }

    suspend fun delete(clipId: String) {
        val existing = audioClipDao.getById(clipId) ?: return
        audioClipDao.deleteById(clipId)
        val path = existing.filePath
        if (path.isNotBlank()) {
            val stillUsedByClip = audioClipDao.countByFilePath(path) > 0
            val stillUsedBySticker = (stickerDao?.countReferencingAudioPath(path) ?: 0) > 0
            if (!stillUsedByClip && !stillUsedBySticker) {
                storage.deleteQuietly(path)
            }
        }
    }
}
