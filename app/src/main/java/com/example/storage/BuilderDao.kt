package com.example.storage

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface BuilderDao {

    // Pages
    @Query("SELECT * FROM project_pages WHERE project_id = :projectId ORDER BY display_order ASC, id ASC")
    fun observePagesForProject(projectId: Long): Flow<List<ProjectPageEntity>>

    @Query("SELECT * FROM project_pages WHERE project_id = :projectId ORDER BY display_order ASC, id ASC")
    suspend fun getPagesForProject(projectId: Long): List<ProjectPageEntity>

    @Query("SELECT * FROM project_pages WHERE id = :pageId LIMIT 1")
    suspend fun getPageById(pageId: Long): ProjectPageEntity?

    @Query("SELECT * FROM project_pages WHERE page_key = :pageKey LIMIT 1")
    suspend fun getPageByKey(pageKey: String): ProjectPageEntity?

    @Query("SELECT * FROM project_pages WHERE project_id = :projectId AND is_home_page = 1 LIMIT 1")
    suspend fun getHomePageForProject(projectId: Long): ProjectPageEntity?

    @Query("SELECT MAX(display_order) FROM project_pages WHERE project_id = :projectId")
    suspend fun getMaxPageOrder(projectId: Long): Int?

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertPage(entity: ProjectPageEntity): Long

    @Update
    suspend fun updatePage(entity: ProjectPageEntity)

    @Delete
    suspend fun deletePage(entity: ProjectPageEntity)

    @Query("UPDATE project_pages SET is_home_page = 0 WHERE project_id = :projectId")
    suspend fun clearHomePageFlagForProject(projectId: Long)

    @Query("UPDATE project_pages SET is_home_page = 1, last_modified_epoch_millis = :timestamp WHERE id = :pageId AND project_id = :projectId")
    suspend fun markHomePage(projectId: Long, pageId: Long, timestamp: Long)

    @Query("UPDATE project_pages SET display_order = :order WHERE id = :pageId")
    suspend fun updatePageOrder(pageId: Long, order: Int)

    @Query("UPDATE project_pages SET last_modified_epoch_millis = :timestamp WHERE id = :pageId")
    suspend fun touchPageModifiedAt(pageId: Long, timestamp: Long)

    // Buttons
    @Query("SELECT * FROM project_buttons WHERE project_id = :projectId ORDER BY display_order ASC, id ASC")
    fun observeButtonsForProject(projectId: Long): Flow<List<ProjectButtonEntity>>

    @Query("SELECT * FROM project_buttons WHERE project_id = :projectId ORDER BY display_order ASC, id ASC")
    suspend fun getButtonsForProject(projectId: Long): List<ProjectButtonEntity>

    @Query("SELECT * FROM project_buttons WHERE page_id = :pageId ORDER BY display_order ASC, id ASC")
    suspend fun getButtonsForPage(pageId: Long): List<ProjectButtonEntity>

    @Query("SELECT * FROM project_buttons WHERE id = :buttonId LIMIT 1")
    suspend fun getButtonById(buttonId: Long): ProjectButtonEntity?

    @Query("SELECT MAX(display_order) FROM project_buttons WHERE page_id = :pageId")
    suspend fun getMaxButtonOrderForPage(pageId: Long): Int?

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertButton(entity: ProjectButtonEntity): Long

    @Update
    suspend fun updateButton(entity: ProjectButtonEntity)

    @Delete
    suspend fun deleteButton(entity: ProjectButtonEntity)

    @Query("DELETE FROM project_buttons WHERE page_id = :pageId")
    suspend fun deleteButtonsForPage(pageId: Long)

    @Query("UPDATE project_buttons SET display_order = :order WHERE id = :buttonId")
    suspend fun updateButtonOrder(buttonId: Long, order: Int)

    @Query("UPDATE project_buttons SET page_id = :targetPageId, display_order = :newOrder, updated_at_epoch_millis = :timestamp WHERE id = :buttonId")
    suspend fun moveButtonToPage(buttonId: Long, targetPageId: Long, newOrder: Int, timestamp: Long)

    @Query("UPDATE project_buttons SET target_page_key = NULL WHERE target_page_key = :deletedPageKey")
    suspend fun clearTargetPageKeyReferences(deletedPageKey: String)

    // Lists
    @Transaction
    @Query("SELECT * FROM project_lists WHERE project_id = :projectId ORDER BY display_order ASC, id ASC")
    fun observeListsWithItemsForProject(projectId: Long): Flow<List<ProjectListWithItems>>

    @Transaction
    @Query("SELECT * FROM project_lists WHERE project_id = :projectId ORDER BY display_order ASC, id ASC")
    suspend fun getListsWithItemsForProject(projectId: Long): List<ProjectListWithItems>

    @Transaction
    @Query("SELECT * FROM project_lists WHERE page_id = :pageId ORDER BY display_order ASC, id ASC")
    suspend fun getListsWithItemsForPage(pageId: Long): List<ProjectListWithItems>

    @Transaction
    @Query("SELECT * FROM project_lists WHERE id = :listId LIMIT 1")
    suspend fun getListWithItemsById(listId: Long): ProjectListWithItems?

    @Query("SELECT * FROM project_lists WHERE id = :listId LIMIT 1")
    suspend fun getListById(listId: Long): ProjectListEntity?

    @Query("SELECT MAX(display_order) FROM project_lists WHERE page_id = :pageId")
    suspend fun getMaxListOrderForPage(pageId: Long): Int?

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertList(entity: ProjectListEntity): Long

    @Update
    suspend fun updateList(entity: ProjectListEntity)

    @Delete
    suspend fun deleteList(entity: ProjectListEntity)

    @Query("DELETE FROM project_lists WHERE page_id = :pageId")
    suspend fun deleteListsForPage(pageId: Long)

    @Query("UPDATE project_lists SET display_order = :order WHERE id = :listId")
    suspend fun updateListOrder(listId: Long, order: Int)

    @Query("UPDATE project_lists SET page_id = :targetPageId, display_order = :newOrder, updated_at_epoch_millis = :timestamp WHERE id = :listId")
    suspend fun moveListToPage(listId: Long, targetPageId: Long, newOrder: Int, timestamp: Long)

    // List Items
    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertListItems(items: List<ProjectListItemEntity>)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertListItem(item: ProjectListItemEntity): Long

    @Update
    suspend fun updateListItem(item: ProjectListItemEntity)

    @Query("DELETE FROM project_list_items WHERE id = :itemId")
    suspend fun deleteListItemById(itemId: Long)

    @Query("DELETE FROM project_list_items WHERE list_id = :listId")
    suspend fun deleteItemsForList(listId: Long)

    // Project-wide atomic clear helpers (for backup restoration inside withTransaction)
    @Query("DELETE FROM project_list_items WHERE project_id = :projectId")
    suspend fun deleteListItemsForProject(projectId: Long)

    @Query("DELETE FROM project_lists WHERE project_id = :projectId")
    suspend fun deleteListsForProject(projectId: Long)

    @Query("DELETE FROM project_buttons WHERE project_id = :projectId")
    suspend fun deleteButtonsForProject(projectId: Long)

    @Query("DELETE FROM project_pages WHERE project_id = :projectId")
    suspend fun deletePagesForProject(projectId: Long)

    // Touch project modified timestamp
    @Query("UPDATE projects SET last_modified_epoch_millis = :timestamp WHERE id = :projectId")
    suspend fun touchProjectModifiedAt(projectId: Long, timestamp: Long)
}
