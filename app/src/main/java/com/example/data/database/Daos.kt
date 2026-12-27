package com.example.data.database

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface StickerDao {
    @Query("SELECT * FROM stickers ORDER BY updatedAt DESC")
    fun observeAll(): Flow<List<StickerEntity>>

    @Query("SELECT * FROM stickers ORDER BY updatedAt DESC LIMIT :limit")
    fun observeRecent(limit: Int): Flow<List<StickerEntity>>

    @Query("SELECT * FROM stickers WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): StickerEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(sticker: StickerEntity)

    @Query("UPDATE stickers SET exportStatus = :status, updatedAt = :updatedAt WHERE id = :id")
    suspend fun updateStatus(id: String, status: String, updatedAt: Long)

    @Query("UPDATE stickers SET isFavorite = :favorite, updatedAt = :updatedAt WHERE id = :id")
    suspend fun setFavorite(id: String, favorite: Boolean, updatedAt: Long)

    @Query("SELECT * FROM stickers WHERE audioPath IS NOT NULL AND audioDurationMs > 0 ORDER BY isFavorite DESC, updatedAt DESC LIMIT :limit")
    suspend fun getTopWidgetStickers(limit: Int = 4): List<StickerEntity>

    @Query("DELETE FROM stickers WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("SELECT COUNT(*) FROM stickers")
    fun observeCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM stickers WHERE previewPath = :path OR whatsappWebpPath = :path OR sourceImagePath = :path")
    suspend fun countReferencingImagePath(path: String): Int

    @Query("SELECT COUNT(*) FROM stickers WHERE audioPath = :path")
    suspend fun countReferencingAudioPath(path: String): Int
}

@Dao
interface StickerPackDao {
    @Query("SELECT * FROM sticker_packs ORDER BY updatedAt DESC")
    fun observeAll(): Flow<List<StickerPackEntity>>

    @Query("SELECT * FROM sticker_packs WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): StickerPackEntity?

    @Query("SELECT * FROM sticker_packs WHERE id = :id LIMIT 1")
    fun observeById(id: String): Flow<StickerPackEntity?>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(pack: StickerPackEntity)

    @Update
    suspend fun update(pack: StickerPackEntity)

    @Query("DELETE FROM sticker_packs WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("SELECT * FROM pack_sticker_cross_ref WHERE packId = :packId ORDER BY sortOrder ASC")
    fun observeCrossRefsForPack(packId: String): Flow<List<PackStickerCrossRef>>

    @Query("SELECT * FROM pack_sticker_cross_ref")
    fun observeAllCrossRefs(): Flow<List<PackStickerCrossRef>>

    @Query("SELECT s.* FROM stickers s INNER JOIN pack_sticker_cross_ref r ON s.id = r.stickerId WHERE r.packId = :packId ORDER BY r.sortOrder ASC")
    fun observeStickersInPack(packId: String): Flow<List<StickerEntity>>

    @Query("SELECT s.* FROM stickers s INNER JOIN pack_sticker_cross_ref r ON s.id = r.stickerId WHERE r.packId = :packId ORDER BY r.sortOrder ASC")
    suspend fun getStickersInPack(packId: String): List<StickerEntity>

    @Query("SELECT packId FROM pack_sticker_cross_ref WHERE stickerId = :stickerId")
    suspend fun getPackIdsForSticker(stickerId: String): List<String>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertCrossRef(ref: PackStickerCrossRef)

    @Query("DELETE FROM pack_sticker_cross_ref WHERE packId = :packId AND stickerId = :stickerId")
    suspend fun removeStickerFromPack(packId: String, stickerId: String)

    @Query("DELETE FROM pack_sticker_cross_ref WHERE packId = :packId")
    suspend fun clearPackRefs(packId: String)

    @Query("SELECT COALESCE(MAX(sortOrder), -1) FROM pack_sticker_cross_ref WHERE packId = :packId")
    suspend fun getMaxSortOrder(packId: String): Int

    @Query("UPDATE sticker_packs SET exportStatus = :status, imageDataVersion = imageDataVersion + 1, updatedAt = :updatedAt WHERE id = :packId")
    suspend fun updateExportStatus(packId: String, status: String, updatedAt: Long)

    @Query("UPDATE sticker_packs SET trayIconPath = :trayIconPath, imageDataVersion = imageDataVersion + 1, updatedAt = :updatedAt WHERE id = :packId")
    suspend fun updateTrayIconPath(packId: String, trayIconPath: String, updatedAt: Long)

    @Transaction
    suspend fun replacePackRefs(packId: String, orderedStickerIds: List<String>) {
        clearPackRefs(packId)
        orderedStickerIds.forEachIndexed { index, stickerId ->
            insertCrossRef(PackStickerCrossRef(packId, stickerId, index))
        }
    }
}

@Dao
interface AudioClipDao {
    @Query("SELECT * FROM audio_clips ORDER BY createdAt DESC")
    fun observeAll(): Flow<List<AudioClipEntity>>

    @Query("SELECT * FROM audio_clips WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): AudioClipEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(clip: AudioClipEntity)

    @Query("DELETE FROM audio_clips WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("SELECT COUNT(*) FROM audio_clips")
    fun observeCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM audio_clips WHERE filePath = :path")
    suspend fun countByFilePath(path: String): Int
}
