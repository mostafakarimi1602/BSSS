package com.example.ui.components

import androidx.annotation.StringRes
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Article
import androidx.compose.material.icons.automirrored.rounded.Chat
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.automirrored.rounded.ViewList
import androidx.compose.material.icons.rounded.Email
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.TouchApp
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.ui.graphics.vector.ImageVector
import com.example.R
import com.example.data.RuntimeActionError
import com.example.models.ActionType
import com.example.models.ActionValidationError

@StringRes
fun ActionType.labelRes(): Int = when (this) {
    ActionType.SHOW_VIDEO -> R.string.action_type_show_video
    ActionType.SHOW_IMAGE -> R.string.action_type_show_image
    ActionType.PLAY_MUSIC -> R.string.action_type_play_music
    ActionType.SHOW_MESSAGE -> R.string.action_type_show_message
    ActionType.OPEN_LIST -> R.string.action_type_open_list
    ActionType.OPEN_PAGE -> R.string.action_type_open_page
    ActionType.OPEN_URL -> R.string.action_type_open_url
    ActionType.CONTACT_US -> R.string.action_type_contact_us
}

fun ActionType.iconVector(): ImageVector = when (this) {
    ActionType.SHOW_VIDEO -> Icons.Rounded.Videocam
    ActionType.SHOW_IMAGE -> Icons.Rounded.Image
    ActionType.PLAY_MUSIC -> Icons.Rounded.MusicNote
    ActionType.SHOW_MESSAGE -> Icons.AutoMirrored.Rounded.Chat
    ActionType.OPEN_LIST -> Icons.AutoMirrored.Rounded.ViewList
    ActionType.OPEN_PAGE -> Icons.AutoMirrored.Rounded.Article
    ActionType.OPEN_URL -> Icons.AutoMirrored.Rounded.OpenInNew
    ActionType.CONTACT_US -> Icons.Rounded.Email
}

fun ActionType?.displayIcon(): ImageVector = this?.iconVector() ?: Icons.Rounded.TouchApp

@StringRes
fun ActionValidationError.messageRes(): Int? = when (this) {
    ActionValidationError.NONE -> null
    ActionValidationError.MEDIA_REQUIRED -> R.string.action_error_media_required
    ActionValidationError.MEDIA_PATH_INVALID -> R.string.action_error_media_path_invalid
    ActionValidationError.MESSAGE_TITLE_EMPTY -> R.string.action_error_message_title_empty
    ActionValidationError.MESSAGE_BODY_EMPTY -> R.string.action_error_message_body_empty
    ActionValidationError.LIST_REQUIRED -> R.string.action_error_list_required
    ActionValidationError.PAGE_REQUIRED -> R.string.action_error_page_required
    ActionValidationError.URL_INVALID -> R.string.action_error_url_invalid
    ActionValidationError.EMAIL_INVALID -> R.string.action_error_email_invalid
}

@StringRes
fun RuntimeActionError.messageRes(): Int = when (this) {
    RuntimeActionError.MISSING_MEDIA -> R.string.action_error_media_missing
    RuntimeActionError.INVALID_MEDIA_PATH -> R.string.action_error_media_path_invalid
    RuntimeActionError.INVALID_URL -> R.string.action_error_url_invalid
    RuntimeActionError.INVALID_EMAIL -> R.string.action_error_email_invalid
    RuntimeActionError.INVALID_MESSAGE -> R.string.action_error_message_body_empty
    RuntimeActionError.DESTINATION_PAGE_NOT_FOUND -> R.string.action_error_page_missing
    RuntimeActionError.DESTINATION_LIST_NOT_FOUND -> R.string.action_error_list_missing
    RuntimeActionError.CROSS_PROJECT_REFERENCE -> R.string.action_error_cross_project
    RuntimeActionError.PROJECT_NOT_FOUND -> R.string.action_error_project_missing
}
