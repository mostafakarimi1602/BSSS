package com.example.settings

import androidx.compose.runtime.Immutable
import com.example.models.AppThemeMode

@Immutable
data class AppSettingsState(
    val themeMode: AppThemeMode = AppThemeMode.SYSTEM,
    val offlineOnlyEnabled: Boolean = true,
    val languageCode: String = "fa",
    val recentColors: List<String> = emptyList(),
    val favoriteColors: List<String> = emptyList(),
    val lastStartupIllustrationIndex: Int = -1
)
