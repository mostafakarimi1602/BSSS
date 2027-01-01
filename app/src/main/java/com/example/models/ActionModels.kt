package com.example.models

import androidx.compose.runtime.Immutable
import org.json.JSONObject
import java.net.URI

enum class ActionType(val key: String) {
    SHOW_VIDEO("show_video"),
    SHOW_IMAGE("show_image"),
    PLAY_MUSIC("play_music"),
    SHOW_MESSAGE("show_message"),
    OPEN_LIST("open_list"),
    OPEN_PAGE("open_page"),
    OPEN_URL("open_url"),
    CONTACT_US("contact_us");

    val isMediaAction: Boolean
        get() = this == SHOW_VIDEO || this == SHOW_IMAGE || this == PLAY_MUSIC

    val mediaKind: MediaKind?
        get() = when (this) {
            SHOW_IMAGE -> MediaKind.IMAGE
            SHOW_VIDEO -> MediaKind.VIDEO
            PLAY_MUSIC -> MediaKind.AUDIO
            else -> null
        }

    companion object {
        fun fromKey(value: String?): ActionType? =
            entries.firstOrNull { it.key == value }
    }
}

enum class ActionSourceType(val key: String) {
    BUTTON("button"),
    LIST_ITEM("list_item");

    companion object {
        fun fromKey(value: String?): ActionSourceType =
            entries.firstOrNull { it.key == value } ?: BUTTON
    }
}

enum class MediaKind(val folderName: String, val defaultExtension: String) {
    IMAGE("images", "jpg"),
    VIDEO("videos", "mp4"),
    AUDIO("audio", "mp3")
}

@Immutable
sealed interface ActionConfig {
    data class ShowVideo(
        val mediaRelativePath: String,
        val displayName: String = "",
        val mimeType: String? = null,
        val sha256: String? = null
    ) : ActionConfig

    data class ShowImage(
        val mediaRelativePath: String,
        val displayName: String = "",
        val mimeType: String? = null,
        val sha256: String? = null
    ) : ActionConfig

    data class PlayMusic(
        val mediaRelativePath: String,
        val displayName: String = "",
        val mimeType: String? = null,
        val sha256: String? = null
    ) : ActionConfig

    data class ShowMessage(
        val title: String,
        val body: String
    ) : ActionConfig

    data class OpenList(
        val targetListId: Long
    ) : ActionConfig

    data class OpenPage(
        val targetPageId: Long,
        val targetPageKey: String? = null
    ) : ActionConfig

    data class OpenUrl(
        val url: String
    ) : ActionConfig

    data class ContactUs(
        val recipientEmail: String,
        val subject: String = "",
        val introMessage: String = ""
    ) : ActionConfig

    val mediaRelativePathOrNull: String?
        get() = when (this) {
            is ShowVideo -> mediaRelativePath
            is ShowImage -> mediaRelativePath
            is PlayMusic -> mediaRelativePath
            else -> null
        }

    val mediaDisplayNameOrNull: String?
        get() = when (this) {
            is ShowVideo -> displayName
            is ShowImage -> displayName
            is PlayMusic -> displayName
            else -> null
        }

    val targetPageIdOrNull: Long?
        get() = (this as? OpenPage)?.targetPageId

    val targetListIdOrNull: Long?
        get() = (this as? OpenList)?.targetListId
}

@Immutable
data class ElementAction(
    val id: Long,
    val projectId: Long,
    val sourceType: ActionSourceType,
    val sourceElementId: Long,
    val actionType: ActionType,
    val config: ActionConfig,
    val createdAtEpochMillis: Long = System.currentTimeMillis(),
    val lastModifiedEpochMillis: Long = System.currentTimeMillis()
)

object ActionConfigCodec {
    fun encode(config: ActionConfig): String {
        val obj = JSONObject()
        when (config) {
            is ActionConfig.ShowVideo -> {
                obj.put("mediaRelativePath", config.mediaRelativePath)
                obj.put("displayName", config.displayName)
                obj.put("mimeType", config.mimeType ?: JSONObject.NULL)
                obj.put("sha256", config.sha256 ?: JSONObject.NULL)
            }
            is ActionConfig.ShowImage -> {
                obj.put("mediaRelativePath", config.mediaRelativePath)
                obj.put("displayName", config.displayName)
                obj.put("mimeType", config.mimeType ?: JSONObject.NULL)
                obj.put("sha256", config.sha256 ?: JSONObject.NULL)
            }
            is ActionConfig.PlayMusic -> {
                obj.put("mediaRelativePath", config.mediaRelativePath)
                obj.put("displayName", config.displayName)
                obj.put("mimeType", config.mimeType ?: JSONObject.NULL)
                obj.put("sha256", config.sha256 ?: JSONObject.NULL)
            }
            is ActionConfig.ShowMessage -> {
                obj.put("title", config.title)
                obj.put("body", config.body)
            }
            is ActionConfig.OpenList -> {
                obj.put("targetListId", config.targetListId)
            }
            is ActionConfig.OpenPage -> {
                obj.put("targetPageId", config.targetPageId)
                obj.put("targetPageKey", config.targetPageKey ?: JSONObject.NULL)
            }
            is ActionConfig.OpenUrl -> {
                obj.put("url", config.url)
            }
            is ActionConfig.ContactUs -> {
                obj.put("recipientEmail", config.recipientEmail)
                obj.put("subject", config.subject)
                obj.put("introMessage", config.introMessage)
            }
        }
        return obj.toString()
    }

    fun decode(actionType: ActionType, jsonString: String): ActionConfig? = try {
        val obj = JSONObject(jsonString)
        when (actionType) {
            ActionType.SHOW_VIDEO -> ActionConfig.ShowVideo(
                mediaRelativePath = obj.optString("mediaRelativePath", ""),
                displayName = obj.optString("displayName", ""),
                mimeType = obj.optString("mimeType", "").ifBlank { null },
                sha256 = obj.optString("sha256", "").ifBlank { null }
            )
            ActionType.SHOW_IMAGE -> ActionConfig.ShowImage(
                mediaRelativePath = obj.optString("mediaRelativePath", ""),
                displayName = obj.optString("displayName", ""),
                mimeType = obj.optString("mimeType", "").ifBlank { null },
                sha256 = obj.optString("sha256", "").ifBlank { null }
            )
            ActionType.PLAY_MUSIC -> ActionConfig.PlayMusic(
                mediaRelativePath = obj.optString("mediaRelativePath", ""),
                displayName = obj.optString("displayName", ""),
                mimeType = obj.optString("mimeType", "").ifBlank { null },
                sha256 = obj.optString("sha256", "").ifBlank { null }
            )
            ActionType.SHOW_MESSAGE -> ActionConfig.ShowMessage(
                title = obj.optString("title", ""),
                body = obj.optString("body", "")
            )
            ActionType.OPEN_LIST -> ActionConfig.OpenList(
                targetListId = obj.optLong("targetListId", -1L)
            )
            ActionType.OPEN_PAGE -> ActionConfig.OpenPage(
                targetPageId = obj.optLong("targetPageId", -1L),
                targetPageKey = obj.optString("targetPageKey", "").ifBlank { null }
            )
            ActionType.OPEN_URL -> ActionConfig.OpenUrl(
                url = obj.optString("url", "")
            )
            ActionType.CONTACT_US -> ActionConfig.ContactUs(
                recipientEmail = obj.optString("recipientEmail", ""),
                subject = obj.optString("subject", ""),
                introMessage = obj.optString("introMessage", "")
            )
        }
    } catch (_: Throwable) {
        null
    }
}

enum class ActionValidationError {
    NONE,
    MEDIA_REQUIRED,
    MEDIA_PATH_INVALID,
    MESSAGE_TITLE_EMPTY,
    MESSAGE_BODY_EMPTY,
    LIST_REQUIRED,
    PAGE_REQUIRED,
    URL_INVALID,
    EMAIL_INVALID
}

object ActionValidator {
    fun isValidHttpUrl(raw: String): Boolean {
        val trimmed = raw.trim()
        if (trimmed.isEmpty() || trimmed.contains(" ")) return false
        return try {
            val uri = URI(trimmed)
            val scheme = uri.scheme?.lowercase() ?: return false
            if (scheme != "http" && scheme != "https") return false
            val host = uri.host?.trim() ?: return false
            host.isNotEmpty() && host.contains(".") || host.equals("localhost", ignoreCase = true)
        } catch (_: Throwable) {
            false
        }
    }

    fun isSafeMediaRelativePath(path: String): Boolean {
        val trimmed = path.trim()
        if (trimmed.isEmpty()) return false
        if (trimmed.startsWith("/") || trimmed.startsWith("\\")) return false
        if (trimmed.contains("..")) return false
        return trimmed.startsWith("projects/") && trimmed.contains("/media/")
    }

    fun validate(config: ActionConfig): ActionValidationError = when (config) {
        is ActionConfig.ShowVideo -> when {
            config.mediaRelativePath.isBlank() -> ActionValidationError.MEDIA_REQUIRED
            !isSafeMediaRelativePath(config.mediaRelativePath) -> ActionValidationError.MEDIA_PATH_INVALID
            else -> ActionValidationError.NONE
        }
        is ActionConfig.ShowImage -> when {
            config.mediaRelativePath.isBlank() -> ActionValidationError.MEDIA_REQUIRED
            !isSafeMediaRelativePath(config.mediaRelativePath) -> ActionValidationError.MEDIA_PATH_INVALID
            else -> ActionValidationError.NONE
        }
        is ActionConfig.PlayMusic -> when {
            config.mediaRelativePath.isBlank() -> ActionValidationError.MEDIA_REQUIRED
            !isSafeMediaRelativePath(config.mediaRelativePath) -> ActionValidationError.MEDIA_PATH_INVALID
            else -> ActionValidationError.NONE
        }
        is ActionConfig.ShowMessage -> when {
            config.title.trim().isEmpty() -> ActionValidationError.MESSAGE_TITLE_EMPTY
            config.body.trim().isEmpty() -> ActionValidationError.MESSAGE_BODY_EMPTY
            else -> ActionValidationError.NONE
        }
        is ActionConfig.OpenList -> if (config.targetListId <= 0L) {
            ActionValidationError.LIST_REQUIRED
        } else {
            ActionValidationError.NONE
        }
        is ActionConfig.OpenPage -> if (config.targetPageId <= 0L) {
            ActionValidationError.PAGE_REQUIRED
        } else {
            ActionValidationError.NONE
        }
        is ActionConfig.OpenUrl -> if (!isValidHttpUrl(config.url)) {
            ActionValidationError.URL_INVALID
        } else {
            ActionValidationError.NONE
        }
        is ActionConfig.ContactUs -> if (!EmailValidator.isValid(config.recipientEmail)) {
            ActionValidationError.EMAIL_INVALID
        } else {
            ActionValidationError.NONE
        }
    }

    fun isSupportedMimeType(kind: MediaKind, mimeType: String?): Boolean {
        if (mimeType.isNullOrBlank()) return true
        val lower = mimeType.lowercase()
        return when (kind) {
            MediaKind.IMAGE -> lower.startsWith("image/")
            MediaKind.VIDEO -> lower.startsWith("video/")
            MediaKind.AUDIO -> lower.startsWith("audio/") || lower == "application/ogg"
        }
    }
}

@Immutable
data class ActionFormState(
    val actionType: ActionType? = null,
    val mediaRelativePath: String = "",
    val mediaDisplayName: String = "",
    val mediaMimeType: String? = null,
    val mediaSha256: String? = null,
    val messageTitle: String = "",
    val messageBody: String = "",
    val targetListId: Long? = null,
    val targetPageId: Long? = null,
    val targetPageKey: String? = null,
    val url: String = "",
    val contactRecipientEmail: String = "",
    val contactSubject: String = "",
    val contactIntroMessage: String = "",
    val validationError: ActionValidationError = ActionValidationError.NONE,
    val isImportingMedia: Boolean = false
) {
    fun toActionConfigOrNull(): ActionConfig? = when (actionType) {
        null -> null
        ActionType.SHOW_VIDEO -> ActionConfig.ShowVideo(
            mediaRelativePath = mediaRelativePath,
            displayName = mediaDisplayName,
            mimeType = mediaMimeType,
            sha256 = mediaSha256
        )
        ActionType.SHOW_IMAGE -> ActionConfig.ShowImage(
            mediaRelativePath = mediaRelativePath,
            displayName = mediaDisplayName,
            mimeType = mediaMimeType,
            sha256 = mediaSha256
        )
        ActionType.PLAY_MUSIC -> ActionConfig.PlayMusic(
            mediaRelativePath = mediaRelativePath,
            displayName = mediaDisplayName,
            mimeType = mediaMimeType,
            sha256 = mediaSha256
        )
        ActionType.SHOW_MESSAGE -> ActionConfig.ShowMessage(
            title = messageTitle.trim(),
            body = messageBody.trim()
        )
        ActionType.OPEN_LIST -> ActionConfig.OpenList(
            targetListId = targetListId ?: -1L
        )
        ActionType.OPEN_PAGE -> ActionConfig.OpenPage(
            targetPageId = targetPageId ?: -1L,
            targetPageKey = targetPageKey
        )
        ActionType.OPEN_URL -> ActionConfig.OpenUrl(
            url = url.trim()
        )
        ActionType.CONTACT_US -> ActionConfig.ContactUs(
            recipientEmail = contactRecipientEmail.trim(),
            subject = contactSubject.trim(),
            introMessage = contactIntroMessage.trim()
        )
    }

    companion object {
        fun fromAction(action: ElementAction?): ActionFormState {
            if (action == null) return ActionFormState()
            return when (val c = action.config) {
                is ActionConfig.ShowVideo -> ActionFormState(
                    actionType = ActionType.SHOW_VIDEO,
                    mediaRelativePath = c.mediaRelativePath,
                    mediaDisplayName = c.displayName,
                    mediaMimeType = c.mimeType,
                    mediaSha256 = c.sha256
                )
                is ActionConfig.ShowImage -> ActionFormState(
                    actionType = ActionType.SHOW_IMAGE,
                    mediaRelativePath = c.mediaRelativePath,
                    mediaDisplayName = c.displayName,
                    mediaMimeType = c.mimeType,
                    mediaSha256 = c.sha256
                )
                is ActionConfig.PlayMusic -> ActionFormState(
                    actionType = ActionType.PLAY_MUSIC,
                    mediaRelativePath = c.mediaRelativePath,
                    mediaDisplayName = c.displayName,
                    mediaMimeType = c.mimeType,
                    mediaSha256 = c.sha256
                )
                is ActionConfig.ShowMessage -> ActionFormState(
                    actionType = ActionType.SHOW_MESSAGE,
                    messageTitle = c.title,
                    messageBody = c.body
                )
                is ActionConfig.OpenList -> ActionFormState(
                    actionType = ActionType.OPEN_LIST,
                    targetListId = c.targetListId
                )
                is ActionConfig.OpenPage -> ActionFormState(
                    actionType = ActionType.OPEN_PAGE,
                    targetPageId = c.targetPageId,
                    targetPageKey = c.targetPageKey
                )
                is ActionConfig.OpenUrl -> ActionFormState(
                    actionType = ActionType.OPEN_URL,
                    url = c.url
                )
                is ActionConfig.ContactUs -> ActionFormState(
                    actionType = ActionType.CONTACT_US,
                    contactRecipientEmail = c.recipientEmail,
                    contactSubject = c.subject,
                    contactIntroMessage = c.introMessage
                )
            }
        }
    }
}
