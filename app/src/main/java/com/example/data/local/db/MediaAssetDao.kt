package com.example.data.local.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface MediaAssetDao {
    @Query("SELECT * FROM media_assets ORDER BY importedAtMillis DESC")
    fun observeAllAssets(): Flow<List<MediaAssetEntity>>

    @Query("SELECT * FROM media_assets WHERE mediaType = :mediaType ORDER BY importedAtMillis DESC")
    fun observeAssetsByType(mediaType: String): Flow<List<MediaAssetEntity>>

    @Query("SELECT * FROM media_assets WHERE id = :assetId LIMIT 1")
    suspend fun getAssetById(assetId: String): MediaAssetEntity?

    @Query("SELECT * FROM media_assets")
    suspend fun getAllAssetsOnce(): List<MediaAssetEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAsset(asset: MediaAssetEntity)

    @Query("UPDATE media_assets SET sourceUri = :newUri, availability = :availability WHERE id = :assetId")
    suspend fun updateAssetUriAndAvailability(assetId: String, newUri: String, availability: String)

    @Query("UPDATE media_assets SET availability = :availability WHERE id = :assetId")
    suspend fun updateAvailability(assetId: String, availability: String)

    @Query("DELETE FROM media_assets WHERE id = :assetId")
    suspend fun deleteAssetById(assetId: String)
}
