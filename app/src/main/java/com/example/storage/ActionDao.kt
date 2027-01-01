package com.example.storage

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface ActionDao {
    @Query("SELECT * FROM element_actions WHERE project_id = :projectId ORDER BY id ASC")
    fun observeActionsForProject(projectId: Long): Flow<List<ElementActionEntity>>

    @Query("SELECT * FROM element_actions WHERE project_id = :projectId ORDER BY id ASC")
    suspend fun getActionsForProject(projectId: Long): List<ElementActionEntity>

    @Query("SELECT * FROM element_actions WHERE id = :actionId LIMIT 1")
    suspend fun getActionById(actionId: Long): ElementActionEntity?

    @Query(
        "SELECT * FROM element_actions " +
            "WHERE project_id = :projectId AND source_type = :sourceType AND source_element_id = :sourceElementId " +
            "LIMIT 1"
    )
    suspend fun getActionForSource(
        projectId: Long,
        sourceType: String,
        sourceElementId: Long
    ): ElementActionEntity?

    @Query(
        "SELECT * FROM element_actions " +
            "WHERE project_id = :projectId AND source_type = :sourceType AND source_element_id IN (:sourceIds)"
    )
    suspend fun getActionsForSources(
        projectId: Long,
        sourceType: String,
        sourceIds: List<Long>
    ): List<ElementActionEntity>

    @Query(
        "SELECT COUNT(*) FROM element_actions " +
            "WHERE project_id = :projectId AND media_relative_path = :relativePath"
    )
    suspend fun countActionsReferencingMedia(projectId: Long, relativePath: String): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAction(entity: ElementActionEntity): Long

    @Update
    suspend fun updateAction(entity: ElementActionEntity)

    @Delete
    suspend fun deleteAction(entity: ElementActionEntity)

    @Query(
        "DELETE FROM element_actions " +
            "WHERE project_id = :projectId AND source_type = :sourceType AND source_element_id = :sourceElementId"
    )
    suspend fun deleteActionForSource(
        projectId: Long,
        sourceType: String,
        sourceElementId: Long
    )

    @Query("DELETE FROM element_actions WHERE project_id = :projectId")
    suspend fun deleteActionsForProject(projectId: Long)
}
