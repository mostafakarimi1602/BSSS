package com.example.settings

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.models.AppThemeMode
import com.example.models.ColorHexUtils
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import org.json.JSONArray

private val Context.barnamehSettingsDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "barnamehsaz_settings"
)

interface SettingsStore {
    val settingsFlow: Flow<AppSettingsState>
    suspend fun updateThemeMode(mode: AppThemeMode)
    suspend fun recordRecentColor(hex: String)
    suspend fun toggleFavoriteColor(hex: String)
    suspend fun updateLastStartupIllustrationIndex(index: Int) {}
}

class DataStoreSettingsStore(
    private val context: Context
) : SettingsStore {

    private object Keys {
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val RECENT_COLORS_JSON = stringPreferencesKey("recent_colors_json")
        val FAVORITE_COLORS_JSON = stringPreferencesKey("favorite_colors_json")
        val LAST_STARTUP_ILLUSTRATION_INDEX = intPreferencesKey("last_startup_illustration_index")
    }

    override val settingsFlow: Flow<AppSettingsState> =
        context.applicationContext.barnamehSettingsDataStore.data.map { prefs ->
            AppSettingsState(
                themeMode = AppThemeMode.fromKey(prefs[Keys.THEME_MODE]),
                recentColors = decodeColorList(prefs[Keys.RECENT_COLORS_JSON]),
                favoriteColors = decodeColorList(prefs[Keys.FAVORITE_COLORS_JSON]),
                lastStartupIllustrationIndex = prefs[Keys.LAST_STARTUP_ILLUSTRATION_INDEX] ?: -1
            )
        }

    override suspend fun updateThemeMode(mode: AppThemeMode) {
        context.applicationContext.barnamehSettingsDataStore.edit { prefs ->
            prefs[Keys.THEME_MODE] = mode.key
        }
    }

    override suspend fun recordRecentColor(hex: String) {
        val normalized = ColorHexUtils.normalizeHexOrNull(hex) ?: return
        context.applicationContext.barnamehSettingsDataStore.edit { prefs ->
            val current = decodeColorList(prefs[Keys.RECENT_COLORS_JSON]).toMutableList()
            current.removeAll { it.equals(normalized, ignoreCase = true) }
            current.add(0, normalized)
            prefs[Keys.RECENT_COLORS_JSON] = encodeColorList(current.take(MAX_RECENT_COLORS))
        }
    }

    override suspend fun toggleFavoriteColor(hex: String) {
        val normalized = ColorHexUtils.normalizeHexOrNull(hex) ?: return
        context.applicationContext.barnamehSettingsDataStore.edit { prefs ->
            val current = decodeColorList(prefs[Keys.FAVORITE_COLORS_JSON]).toMutableList()
            val removed = current.removeAll { it.equals(normalized, ignoreCase = true) }
            if (!removed) {
                current.add(0, normalized)
            }
            prefs[Keys.FAVORITE_COLORS_JSON] = encodeColorList(current.take(MAX_FAVORITE_COLORS))
        }
    }

    override suspend fun updateLastStartupIllustrationIndex(index: Int) {
        context.applicationContext.barnamehSettingsDataStore.edit { prefs ->
            prefs[Keys.LAST_STARTUP_ILLUSTRATION_INDEX] = index
        }
    }

    private fun decodeColorList(raw: String?): List<String> {
        if (raw.isNullOrBlank()) return emptyList()
        return try {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val norm = ColorHexUtils.normalizeHexOrNull(arr.optString(i, ""))
                    if (norm != null && none { it.equals(norm, ignoreCase = true) }) {
                        add(norm)
                    }
                }
            }
        } catch (_: Throwable) {
            emptyList()
        }
    }

    private fun encodeColorList(colors: List<String>): String =
        JSONArray().apply { colors.forEach { put(it) } }.toString()

    companion object {
        const val MAX_RECENT_COLORS = 12
        const val MAX_FAVORITE_COLORS = 24
    }
}
