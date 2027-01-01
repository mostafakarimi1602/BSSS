package com.example.models

import androidx.compose.runtime.Immutable

enum class ButtonIconKey(val key: String) {
    NONE("none"),
    ADD("add"),
    CHECK("check"),
    STAR("star"),
    PHONE("phone"),
    EMAIL("email"),
    INFO("info"),
    HOME("home"),
    SHARE("share"),
    HEART("heart"),
    CART("cart"),
    SETTINGS("settings");

    companion object {
        fun fromKey(value: String?): ButtonIconKey =
            entries.firstOrNull { it.key == value } ?: NONE
    }
}

enum class ButtonWidthMode {
    FULL_WIDTH,
    WRAP_CONTENT,
    CUSTOM
}

enum class MoveDirection {
    UP,
    DOWN
}

@Immutable
data class ProjectButton(
    val id: Long,
    val projectId: Long,
    val pageId: Long,
    val name: String,
    val displayText: String,
    val backgroundColorHex: String = "#0F4C81",
    val textColorHex: String = "#FFFFFF",
    val textSizeSp: Int = 15,
    val widthDp: Int = WIDTH_MATCH_PARENT,
    val heightDp: Int = 52,
    val cornerRadiusDp: Int = 14,
    val iconKey: ButtonIconKey = ButtonIconKey.NONE,
    val targetPageKey: String? = null,
    val displayOrder: Int = 0,
    val isEnabled: Boolean = true,
    val updatedAtEpochMillis: Long = System.currentTimeMillis(),
    val elementId: String = "",
    val gradientStyle: BackgroundGradientStyle? = null,
    val customIconKey: String? = null,
    val iconColorHex: String? = null,
    val isPremium: Boolean = false,
    val lockedBgColorHex: String? = null,
    val lockedTextColorHex: String? = null,
    val lockedMessage: String? = null
) {
    val effectiveElementId: String
        get() = elementId.ifBlank { IdentifierValidator.defaultFor("btn", id) }

    val effectiveIconKey: String
        get() = customIconKey?.takeIf { it.isNotBlank() } ?: iconKey.key

    val effectiveGradientStyle: BackgroundGradientStyle
        get() = gradientStyle?.normalized(backgroundColorHex)
            ?: BackgroundGradientStyle.solid(backgroundColorHex)

    val premiumConfig: PremiumConfig
        get() = PremiumConfig(
            isPremium = isPremium,
            lockedBgColorHex = lockedBgColorHex,
            lockedTextColorHex = lockedTextColorHex,
            lockedMessage = lockedMessage
        )

    val widthMode: ButtonWidthMode
        get() = when {
            widthDp == WIDTH_MATCH_PARENT -> ButtonWidthMode.FULL_WIDTH
            widthDp == WIDTH_WRAP_CONTENT -> ButtonWidthMode.WRAP_CONTENT
            else -> ButtonWidthMode.CUSTOM
        }

    companion object {
        const val WIDTH_MATCH_PARENT = -1
        const val WIDTH_WRAP_CONTENT = 0
        const val MIN_CUSTOM_WIDTH_DP = 80
        const val MAX_CUSTOM_WIDTH_DP = 320
        const val MIN_HEIGHT_DP = 40
        const val MAX_HEIGHT_DP = 100
        const val MIN_TEXT_SIZE_SP = 11
        const val MAX_TEXT_SIZE_SP = 28
        const val MIN_CORNER_RADIUS_DP = 0
        const val MAX_CORNER_RADIUS_DP = 32
    }
}

@Immutable
data class ProjectListItem(
    val id: Long,
    val listId: Long,
    val projectId: Long,
    val title: String,
    val subtitle: String = "",
    val displayOrder: Int = 0,
    val elementId: String = ""
) {
    val effectiveElementId: String
        get() = elementId.ifBlank { IdentifierValidator.defaultFor("item", id) }
}

@Immutable
data class ProjectList(
    val id: Long,
    val projectId: Long,
    val pageId: Long,
    val name: String,
    val title: String,
    val backgroundColorHex: String = "#FFFFFF",
    val textColorHex: String = "#141C24",
    val textSizeSp: Int = 15,
    val itemSpacingDp: Int = 8,
    val displayOrder: Int = 0,
    val isEnabled: Boolean = true,
    val items: List<ProjectListItem> = emptyList(),
    val updatedAtEpochMillis: Long = System.currentTimeMillis(),
    val elementId: String = "",
    val gradientStyle: BackgroundGradientStyle? = null,
    val isPremium: Boolean = false,
    val lockedBgColorHex: String? = null,
    val lockedTextColorHex: String? = null,
    val lockedMessage: String? = null
) {
    val effectiveElementId: String
        get() = elementId.ifBlank { IdentifierValidator.defaultFor("lst", id) }

    val effectiveGradientStyle: BackgroundGradientStyle
        get() = gradientStyle?.normalized(backgroundColorHex)
            ?: BackgroundGradientStyle.solid(backgroundColorHex, "#FFFFFF")

    val premiumConfig: PremiumConfig
        get() = PremiumConfig(
            isPremium = isPremium,
            lockedBgColorHex = lockedBgColorHex,
            lockedTextColorHex = lockedTextColorHex,
            lockedMessage = lockedMessage
        )

    companion object {
        const val MIN_TEXT_SIZE_SP = 11
        const val MAX_TEXT_SIZE_SP = 26
        const val MIN_SPACING_DP = 0
        const val MAX_SPACING_DP = 24
    }
}

@Immutable
sealed interface CanvasElement {
    val key: String
    val projectId: Long
    val pageId: Long
    val displayOrder: Int
    val isEnabled: Boolean

    data class ButtonElement(val button: ProjectButton) : CanvasElement {
        override val key: String get() = "btn_${button.id}"
        override val projectId: Long get() = button.projectId
        override val pageId: Long get() = button.pageId
        override val displayOrder: Int get() = button.displayOrder
        override val isEnabled: Boolean get() = button.isEnabled
    }

    data class ListElement(val list: ProjectList) : CanvasElement {
        override val key: String get() = "lst_${list.id}"
        override val projectId: Long get() = list.projectId
        override val pageId: Long get() = list.pageId
        override val displayOrder: Int get() = list.displayOrder
        override val isEnabled: Boolean get() = list.isEnabled
    }
}

@Immutable
data class ButtonFormState(
    val projectId: Long = 0L,
    val pageId: Long = 0L,
    val editingButtonId: Long? = null,
    val elementId: String = "",
    val name: String = "",
    val displayText: String = "",
    val backgroundColorHex: String = "#0F4C81",
    val gradientStyle: BackgroundGradientStyle = BackgroundGradientStyle.solid("#0F4C81"),
    val textColorHex: String = "#FFFFFF",
    val textSizeSp: Int = 15,
    val widthMode: ButtonWidthMode = ButtonWidthMode.FULL_WIDTH,
    val customWidthDp: Int = 200,
    val heightDp: Int = 52,
    val cornerRadiusDp: Int = 14,
    val iconKey: ButtonIconKey = ButtonIconKey.NONE,
    val customIconKey: String? = null,
    val iconColorHex: String? = null,
    val targetPageKey: String? = null,
    val isEnabled: Boolean = true,
    val isPremium: Boolean = false,
    val lockedBgColorHex: String = "#455A64",
    val lockedTextColorHex: String = "#FFFFFF",
    val lockedMessage: String = "",
    val action: ActionFormState = ActionFormState(),
    val nameError: Boolean = false,
    val displayTextError: Boolean = false,
    val elementIdError: IdentifierValidationError = IdentifierValidationError.NONE,
    val isSaving: Boolean = false
) {
    val isEditMode: Boolean get() = editingButtonId != null
    val effectiveIconKey: String
        get() = customIconKey?.takeIf { it.isNotBlank() } ?: iconKey.key
    val resolvedWidthDp: Int
        get() = when (widthMode) {
            ButtonWidthMode.FULL_WIDTH -> ProjectButton.WIDTH_MATCH_PARENT
            ButtonWidthMode.WRAP_CONTENT -> ProjectButton.WIDTH_WRAP_CONTENT
            ButtonWidthMode.CUSTOM -> customWidthDp.coerceIn(
                ProjectButton.MIN_CUSTOM_WIDTH_DP,
                ProjectButton.MAX_CUSTOM_WIDTH_DP
            )
        }
}

@Immutable
data class ListItemDraft(
    val tempId: Long,
    val persistedId: Long? = null,
    val elementId: String = "",
    val title: String,
    val subtitle: String = "",
    val action: ActionFormState = ActionFormState()
)

@Immutable
data class ListFormState(
    val projectId: Long = 0L,
    val pageId: Long = 0L,
    val editingListId: Long? = null,
    val elementId: String = "",
    val name: String = "",
    val title: String = "",
    val backgroundColorHex: String = "#FFFFFF",
    val gradientStyle: BackgroundGradientStyle = BackgroundGradientStyle.solid("#FFFFFF", "#FFFFFF"),
    val textColorHex: String = "#141C24",
    val textSizeSp: Int = 15,
    val itemSpacingDp: Int = 8,
    val isEnabled: Boolean = true,
    val isPremium: Boolean = false,
    val lockedBgColorHex: String = "#ECEFF1",
    val lockedTextColorHex: String = "#37474F",
    val lockedMessage: String = "",
    val items: List<ListItemDraft> = emptyList(),
    val nameError: Boolean = false,
    val titleError: Boolean = false,
    val elementIdError: IdentifierValidationError = IdentifierValidationError.NONE,
    val isSaving: Boolean = false
) {
    val isEditMode: Boolean get() = editingListId != null
}
