package com.example.navigation

import androidx.annotation.StringRes
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.ui.graphics.vector.ImageVector
import com.example.R

object BarnamehRoutes {
    const val HOME = "home"
    const val PROJECTS = "projects"
    const val SETTINGS = "settings"
    const val NEW_PROJECT = "new_project"
    const val ARG_PROJECT_ID = "projectId"
    const val ARG_PAGE_ID = "pageId"
    const val ARG_BUTTON_ID = "buttonId"
    const val ARG_LIST_ID = "listId"
    const val EDIT_PROJECT = "edit_project/{$ARG_PROJECT_ID}"
    const val PROJECT_EDITOR = "project_editor/{$ARG_PROJECT_ID}"
    const val PAGES_MANAGER = "pages_manager/{$ARG_PROJECT_ID}"
    const val BUTTON_BUILDER =
        "button_builder/{$ARG_PROJECT_ID}?$ARG_PAGE_ID={$ARG_PAGE_ID}&$ARG_BUTTON_ID={$ARG_BUTTON_ID}"
    const val LIST_BUILDER =
        "list_builder/{$ARG_PROJECT_ID}?$ARG_PAGE_ID={$ARG_PAGE_ID}&$ARG_LIST_ID={$ARG_LIST_ID}"
    const val RUNTIME_PREVIEW =
        "runtime_preview/{$ARG_PROJECT_ID}?$ARG_PAGE_ID={$ARG_PAGE_ID}"
    const val BACKUP_MANAGER = "backup_manager/{$ARG_PROJECT_ID}"
    const val APK_BUILDER = "apk_builder/{$ARG_PROJECT_ID}"
    const val SPLASH_DESIGNER = "splash_designer/{$ARG_PROJECT_ID}"
    const val WALLET = "wallet"

    fun editProjectRoute(projectId: Long): String = "edit_project/$projectId"
    fun projectEditorRoute(projectId: Long): String = "project_editor/$projectId"
    fun pagesManagerRoute(projectId: Long): String = "pages_manager/$projectId"
    fun buttonBuilderRoute(projectId: Long, pageId: Long = -1L, buttonId: Long = -1L): String =
        "button_builder/$projectId?$ARG_PAGE_ID=$pageId&$ARG_BUTTON_ID=$buttonId"
    fun listBuilderRoute(projectId: Long, pageId: Long = -1L, listId: Long = -1L): String =
        "list_builder/$projectId?$ARG_PAGE_ID=$pageId&$ARG_LIST_ID=$listId"
    fun runtimePreviewRoute(projectId: Long, pageId: Long = -1L): String =
        "runtime_preview/$projectId?$ARG_PAGE_ID=$pageId"
    fun backupManagerRoute(projectId: Long): String = "backup_manager/$projectId"
    fun apkBuilderRoute(projectId: Long): String = "apk_builder/$projectId"
    fun splashDesignerRoute(projectId: Long): String = "splash_designer/$projectId"
}

enum class BottomNavDestination(
    val route: String,
    @StringRes val labelRes: Int,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val testTag: String
) {
    HOME(
        route = BarnamehRoutes.HOME,
        labelRes = R.string.nav_home,
        selectedIcon = Icons.Filled.Home,
        unselectedIcon = Icons.Outlined.Home,
        testTag = "nav_item_home"
    ),
    PROJECTS(
        route = BarnamehRoutes.PROJECTS,
        labelRes = R.string.nav_projects,
        selectedIcon = Icons.Filled.Folder,
        unselectedIcon = Icons.Outlined.Folder,
        testTag = "nav_item_projects"
    ),
    SETTINGS(
        route = BarnamehRoutes.SETTINGS,
        labelRes = R.string.nav_settings,
        selectedIcon = Icons.Filled.Settings,
        unselectedIcon = Icons.Outlined.Settings,
        testTag = "nav_item_settings"
    )
}
