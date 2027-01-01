package com.example.storage

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface ProjectDao {

    @Query("SELECT * FROM projects ORDER BY last_modified_epoch_millis DESC")
    fun observeAllProjects(): Flow<List<ProjectEntity>>

    @Query("SELECT * FROM projects WHERE id = :projectId LIMIT 1")
    fun observeProjectById(projectId: Long): Flow<ProjectEntity?>

    @Query("SELECT * FROM projects WHERE id = :projectId LIMIT 1")
    suspend fun getProjectById(projectId: Long): ProjectEntity?

    @Query("SELECT * FROM projects WHERE storage_id = :storageId LIMIT 1")
    suspend fun getProjectByStorageId(storageId: String): ProjectEntity?

    @Query("SELECT * FROM projects WHERE LOWER(package_name) = LOWER(:packageName) LIMIT 1")
    suspend fun getProjectByPackageName(packageName: String): ProjectEntity?

    @Query("SELECT * FROM projects ORDER BY last_modified_epoch_millis DESC")
    suspend fun getAllProjects(): List<ProjectEntity>

    @Query("SELECT COUNT(*) FROM projects WHERE LOWER(package_name) = LOWER(:packageName)")
    suspend fun countByPackageName(packageName: String): Int

    @Query(
        "SELECT COUNT(*) FROM projects " +
            "WHERE LOWER(package_name) = LOWER(:packageName) AND id != :excludeId"
    )
    suspend fun countByPackageNameExcluding(packageName: String, excludeId: Long): Int

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertProject(entity: ProjectEntity): Long

    @Update
    suspend fun updateProject(entity: ProjectEntity)

    @Delete
    suspend fun deleteProject(entity: ProjectEntity)
}
