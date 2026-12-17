package com.example.data.local.db

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "projects")
data class ProjectEntity(
    @PrimaryKey val id: String,
    val name: String,
    val studioType: String,
    val lastOpenedMode: String,
    val schemaVersion: Int,
    val manifestJson: String,
    val thumbnailUri: String?,
    val createdAtMillis: Long,
    val updatedAtMillis: Long,
    val lastAutosavedAtMillis: Long,
    val isRecoveredDraft: Boolean = false,
    val status: String = "DRAFT",
)

@Entity(tableName = "media_assets")
data class MediaAssetEntity(
    @PrimaryKey val id: String,
    val displayName: String,
    val sourceUri: String,
    val localManagedPath: String?,
    val mediaType: String,
    val mimeType: String,
    val fileSizeBytes: Long,
    val width: Int,
    val height: Int,
    val durationMs: Long,
    val sampleRateHz: Int,
    val availability: String,
    val importedAtMillis: Long,
)

@Entity(
    tableName = "project_media_links",
    primaryKeys = ["projectId", "assetId"],
    foreignKeys = [
        ForeignKey(
            entity = ProjectEntity::class,
            parentColumns = ["id"],
            childColumns = ["projectId"],
            onDelete = ForeignKey.CASCADE,
        ),
        ForeignKey(
            entity = MediaAssetEntity::class,
            parentColumns = ["id"],
            childColumns = ["assetId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index("projectId"), Index("assetId")],
)
data class ProjectMediaCrossRef(
    val projectId: String,
    val assetId: String,
    val linkedAtMillis: Long,
)
