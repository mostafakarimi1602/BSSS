package com.example.models

import androidx.compose.runtime.Immutable

enum class PageIconKey(val key: String) {
    NONE("none"),
    HOME("home"),
    DASHBOARD("dashboard"),
    LIST("list"),
    STAR("star"),
    INFO("info"),
    SHOP("shop"),
    PERSON("person"),
    HEART("heart"),
    BOOK("book"),
    SETTINGS("settings");

    companion object {
        fun fromKey(value: String?): PageIconKey =
            entries.firstOrNull { it.key == value } ?: NONE
    }
}

/**
 * Stable reference to a destination page inside a project.
 * Prepared for future navigation actions in Phase 5.
 */
@Immutable
data class PageReference(
    val pageId: Long,
    val pageKey: String,
    val projectId: Long
)

@Immutable
data class ProjectPage(
    val id: Long,
    val pageKey: String,
    val projectId: Long,
    val name: String,
    val title: String,
    val iconKey: PageIconKey = PageIconKey.NONE,
    val displayOrder: Int = 0,
    val isHomePage: Boolean = false,
    val createdAtEpochMillis: Long = System.currentTimeMillis(),
    val lastModifiedEpochMillis: Long = System.currentTimeMillis(),
    val elementCount: Int = 0,
    val elementId: String = ""
) {
    val effectiveElementId: String
        get() = elementId.ifBlank { IdentifierValidator.defaultFor("page", id) }

    fun toPageReference(): PageReference = PageReference(
        pageId = id,
        pageKey = pageKey,
        projectId = projectId
    )
}

@Immutable
data class PageFormState(
    val projectId: Long = 0L,
    val editingPageId: Long? = null,
    val elementId: String = "",
    val name: String = "",
    val title: String = "",
    val iconKey: PageIconKey = PageIconKey.NONE,
    val isHomePage: Boolean = false,
    val nameError: Boolean = false,
    val titleError: Boolean = false,
    val elementIdError: IdentifierValidationError = IdentifierValidationError.NONE
) {
    val isEditMode: Boolean get() = editingPageId != null
}

enum class DeletePageElementStrategy {
    MOVE_TO_PAGE,
    DELETE_ELEMENTS
}

@Immutable
data class PendingPageDeletion(
    val page: ProjectPage,
    val otherPages: List<ProjectPage>,
    val assignedElementsCount: Int
)
