package com.example.data.local.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface ProjectDao {
    @Query("SELECT * FROM projects ORDER BY updatedAtMillis DESC")
    fun observeAllProjects(): Flow<List<ProjectEntity>>

    @Query("SELECT * FROM projects WHERE studioType = :studioType ORDER BY updatedAtMillis DESC")
    fun observeProjectsByStudio(studioType: String): Flow<List<ProjectEntity>>

    @Query("SELECT * FROM projects WHERE id = :projectId LIMIT 1")
    fun observeProjectById(projectId: String): Flow<ProjectEntity?>

    @Query("SELECT * FROM projects WHERE id = :projectId LIMIT 1")
    suspend fun getProjectById(projectId: String): ProjectEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertProject(project: ProjectEntity)

    @Update
    suspend fun updateProject(project: ProjectEntity)

    @Query("UPDATE projects SET status = :status, updatedAtMillis = :updatedAtMillis WHERE id = :projectId")
    suspend fun updateProjectStatus(projectId: String, status: String, updatedAtMillis: Long)

    @Query("DELETE FROM projects WHERE id = :projectId")
    suspend fun deleteProjectById(projectId: String)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun linkMediaToProject(crossRef: ProjectMediaCrossRef)

    @Query("DELETE FROM project_media_links WHERE projectId = :projectId AND assetId = :assetId")
    suspend fun unlinkMediaFromProject(projectId: String, assetId: String)

    @Query(
        """
        SELECT media_assets.* FROM media_assets
        INNER JOIN project_media_links ON media_assets.id = project_media_links.assetId
        WHERE project_media_links.projectId = :projectId
        ORDER BY project_media_links.linkedAtMillis DESC
        """
    )
    fun observeLinkedAssetsForProject(projectId: String): Flow<List<MediaAssetEntity>>
}
