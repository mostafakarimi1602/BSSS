package com.example.storage

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface BuildDao {
    @Query("SELECT * FROM project_build_configs WHERE project_id = :projectId LIMIT 1")
    suspend fun getBuildConfig(projectId: Long): BuildConfigEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertBuildConfig(entity: BuildConfigEntity): Long

    @Query("SELECT * FROM build_records WHERE project_id = :projectId ORDER BY created_at_epoch_millis DESC LIMIT 20")
    fun observeBuildRecords(projectId: Long): Flow<List<BuildRecordEntity>>

    @Query("SELECT * FROM build_records WHERE project_id = :projectId ORDER BY created_at_epoch_millis DESC LIMIT 20")
    suspend fun getBuildRecords(projectId: Long): List<BuildRecordEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertBuildRecord(entity: BuildRecordEntity): Long

    @Query("DELETE FROM build_records WHERE project_id = :projectId")
    suspend fun deleteRecordsForProject(projectId: Long)
}
