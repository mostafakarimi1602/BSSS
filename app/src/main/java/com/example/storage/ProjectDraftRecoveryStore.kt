package com.example.storage

import android.content.Context
import com.example.models.ActionFormState
import com.example.models.ActionType
import com.example.models.ActionValidationError
import com.example.models.ButtonFormState
import com.example.models.ButtonIconKey
import com.example.models.ButtonWidthMode
import com.example.models.ListFormState
import com.example.models.ListItemDraft
import com.example.models.UnsavedDraftSnapshot
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Atomic local draft persistence so unsaved editor changes can be recovered
 * after unexpected app termination.
 */
class ProjectDraftRecoveryStore(context: Context) {

    private val recoveryDir: File = File(context.applicationContext.filesDir, RECOVERY_DIR_NAME)

    suspend fun saveButtonDraft(state: ButtonFormState) = withContext(Dispatchers.IO) {
        if (state.projectId <= 0L) return@withContext
        val payload = JSONObject().apply {
            put("editingButtonId", state.editingButtonId ?: JSONObject.NULL)
            put("name", state.name)
            put("displayText", state.displayText)
            put("backgroundColorHex", state.backgroundColorHex)
            put("textColorHex", state.textColorHex)
            put("textSizeSp", state.textSizeSp)
            put("widthMode", state.widthMode.name)
            put("customWidthDp", state.customWidthDp)
            put("heightDp", state.heightDp)
            put("cornerRadiusDp", state.cornerRadiusDp)
            put("iconKey", state.iconKey.key)
            put("targetPageKey", state.targetPageKey ?: JSONObject.NULL)
            put("isEnabled", state.isEnabled)
            put("action", encodeActionForm(state.action))
        }
        writeDraft(
            UnsavedDraftSnapshot(
                projectId = state.projectId,
                formType = FORM_TYPE_BUTTON,
                targetPageId = state.pageId,
                editingElementId = state.editingButtonId,
                payloadJson = payload.toString(),
                savedAtEpochMillis = System.currentTimeMillis()
            )
        )
    }

    suspend fun saveListDraft(state: ListFormState) = withContext(Dispatchers.IO) {
        if (state.projectId <= 0L) return@withContext
        val payload = JSONObject().apply {
            put("editingListId", state.editingListId ?: JSONObject.NULL)
            put("name", state.name)
            put("title", state.title)
            put("backgroundColorHex", state.backgroundColorHex)
            put("textColorHex", state.textColorHex)
            put("textSizeSp", state.textSizeSp)
            put("itemSpacingDp", state.itemSpacingDp)
            put("isEnabled", state.isEnabled)
            put("items", JSONArray().apply {
                state.items.forEach { item ->
                    put(JSONObject().apply {
                        put("tempId", item.tempId)
                        put("persistedId", item.persistedId ?: JSONObject.NULL)
                        put("title", item.title)
                        put("subtitle", item.subtitle)
                        put("action", encodeActionForm(item.action))
                    })
                }
            })
        }
        writeDraft(
            UnsavedDraftSnapshot(
                projectId = state.projectId,
                formType = FORM_TYPE_LIST,
                targetPageId = state.pageId,
                editingElementId = state.editingListId,
                payloadJson = payload.toString(),
                savedAtEpochMillis = System.currentTimeMillis()
            )
        )
    }

    suspend fun loadDraftForProject(projectId: Long): UnsavedDraftSnapshot? =
        withContext(Dispatchers.IO) {
            val file = draftFile(projectId)
            if (!file.exists()) return@withContext null
            try {
                val json = JSONObject(file.readText(Charsets.UTF_8))
                UnsavedDraftSnapshot(
                    projectId = json.optLong("projectId", projectId),
                    formType = json.optString("formType", FORM_TYPE_BUTTON),
                    targetPageId = json.optLong("targetPageId", 0L),
                    editingElementId = json.optLong("editingElementId", -1L).takeIf { it > 0L },
                    payloadJson = json.optString("payloadJson", ""),
                    savedAtEpochMillis = json.optLong("savedAtEpochMillis", 0L)
                ).takeIf { it.payloadJson.isNotBlank() }
            } catch (_: Throwable) {
                file.delete()
                null
            }
        }

    suspend fun clearDraft(projectId: Long) = withContext(Dispatchers.IO) {
        val file = draftFile(projectId)
        if (file.exists()) {
            file.delete()
        }
    }

    fun decodeButtonDraft(snapshot: UnsavedDraftSnapshot): ButtonFormState? = try {
        val obj = JSONObject(snapshot.payloadJson)
        val widthMode = runCatching {
            ButtonWidthMode.valueOf(obj.optString("widthMode", ButtonWidthMode.FULL_WIDTH.name))
        }.getOrDefault(ButtonWidthMode.FULL_WIDTH)
        ButtonFormState(
            projectId = snapshot.projectId,
            pageId = snapshot.targetPageId,
            editingButtonId = snapshot.editingElementId,
            name = obj.optString("name", ""),
            displayText = obj.optString("displayText", ""),
            backgroundColorHex = obj.optString("backgroundColorHex", "#0F4C81"),
            textColorHex = obj.optString("textColorHex", "#FFFFFF"),
            textSizeSp = obj.optInt("textSizeSp", 15),
            widthMode = widthMode,
            customWidthDp = obj.optInt("customWidthDp", 200),
            heightDp = obj.optInt("heightDp", 52),
            cornerRadiusDp = obj.optInt("cornerRadiusDp", 14),
            iconKey = ButtonIconKey.fromKey(obj.optString("iconKey", ButtonIconKey.NONE.key)),
            targetPageKey = obj.optString("targetPageKey", "").ifBlank { null },
            isEnabled = obj.optBoolean("isEnabled", true),
            action = obj.optJSONObject("action")?.let(::decodeActionForm) ?: ActionFormState()
        )
    } catch (_: Throwable) {
        null
    }

    fun decodeListDraft(snapshot: UnsavedDraftSnapshot): ListFormState? = try {
        val obj = JSONObject(snapshot.payloadJson)
        val itemsArray = obj.optJSONArray("items") ?: JSONArray()
        val items = buildList {
            for (i in 0 until itemsArray.length()) {
                val itemObj = itemsArray.optJSONObject(i) ?: continue
                add(
                    ListItemDraft(
                        tempId = itemObj.optLong("tempId", -(i + 1L)),
                        persistedId = itemObj.optLong("persistedId", -1L).takeIf { it > 0L },
                        title = itemObj.optString("title", ""),
                        subtitle = itemObj.optString("subtitle", ""),
                        action = itemObj.optJSONObject("action")?.let(::decodeActionForm)
                            ?: ActionFormState()
                    )
                )
            }
        }
        ListFormState(
            projectId = snapshot.projectId,
            pageId = snapshot.targetPageId,
            editingListId = snapshot.editingElementId,
            name = obj.optString("name", ""),
            title = obj.optString("title", ""),
            backgroundColorHex = obj.optString("backgroundColorHex", "#FFFFFF"),
            textColorHex = obj.optString("textColorHex", "#141C24"),
            textSizeSp = obj.optInt("textSizeSp", 15),
            itemSpacingDp = obj.optInt("itemSpacingDp", 8),
            isEnabled = obj.optBoolean("isEnabled", true),
            items = items
        )
    } catch (_: Throwable) {
        null
    }

    private fun writeDraft(snapshot: UnsavedDraftSnapshot) {
        recoveryDir.mkdirs()
        val target = draftFile(snapshot.projectId)
        val temp = File(recoveryDir, "${target.name}.tmp")
        val envelope = JSONObject().apply {
            put("projectId", snapshot.projectId)
            put("formType", snapshot.formType)
            put("targetPageId", snapshot.targetPageId)
            put("editingElementId", snapshot.editingElementId ?: JSONObject.NULL)
            put("payloadJson", snapshot.payloadJson)
            put("savedAtEpochMillis", snapshot.savedAtEpochMillis)
        }
        try {
            temp.writeText(envelope.toString(), Charsets.UTF_8)
            if (target.exists()) target.delete()
            if (!temp.renameTo(target)) {
                temp.copyTo(target, overwrite = true)
                temp.delete()
            }
        } catch (t: Throwable) {
            temp.delete()
        }
    }

    private fun encodeActionForm(state: ActionFormState): JSONObject = JSONObject().apply {
        put("actionType", state.actionType?.key ?: JSONObject.NULL)
        put("mediaRelativePath", state.mediaRelativePath)
        put("mediaDisplayName", state.mediaDisplayName)
        put("mediaMimeType", state.mediaMimeType ?: JSONObject.NULL)
        put("mediaSha256", state.mediaSha256 ?: JSONObject.NULL)
        put("messageTitle", state.messageTitle)
        put("messageBody", state.messageBody)
        put("targetListId", state.targetListId ?: JSONObject.NULL)
        put("targetPageId", state.targetPageId ?: JSONObject.NULL)
        put("targetPageKey", state.targetPageKey ?: JSONObject.NULL)
        put("url", state.url)
    }

    private fun decodeActionForm(obj: JSONObject): ActionFormState = ActionFormState(
        actionType = obj.optString("actionType", "").ifBlank { null }?.let { ActionType.fromKey(it) },
        mediaRelativePath = obj.optString("mediaRelativePath", ""),
        mediaDisplayName = obj.optString("mediaDisplayName", ""),
        mediaMimeType = obj.optString("mediaMimeType", "").ifBlank { null },
        mediaSha256 = obj.optString("mediaSha256", "").ifBlank { null },
        messageTitle = obj.optString("messageTitle", ""),
        messageBody = obj.optString("messageBody", ""),
        targetListId = obj.optLong("targetListId", -1L).takeIf { it > 0L },
        targetPageId = obj.optLong("targetPageId", -1L).takeIf { it > 0L },
        targetPageKey = obj.optString("targetPageKey", "").ifBlank { null },
        url = obj.optString("url", ""),
        validationError = ActionValidationError.NONE
    )

    private fun draftFile(projectId: Long): File = File(recoveryDir, "draft_project_$projectId.json")

    companion object {
        const val RECOVERY_DIR_NAME = "recovery"
        const val FORM_TYPE_BUTTON = "button"
        const val FORM_TYPE_LIST = "list"
    }
}
