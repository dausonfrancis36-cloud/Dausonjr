package com.example.data.local.preferences

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.domain.model.EditingMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.studioDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "dauson_studio_preferences"
)

data class StudioSettings(
    val editingMode: EditingMode = EditingMode.STANDARD,
    val darkThemeEnabled: Boolean = true,
    val proxyEditingEnabled: Boolean = false,
    val autosaveEnabled: Boolean = true,
)

class StudioPreferencesRepository(
    private val context: Context,
) {
    private object Keys {
        val EDITING_MODE = stringPreferencesKey("editing_mode")
        val DARK_THEME = booleanPreferencesKey("dark_theme_enabled")
        val PROXY_EDITING = booleanPreferencesKey("proxy_editing_enabled")
        val AUTOSAVE = booleanPreferencesKey("autosave_enabled")
    }

    val settingsFlow: Flow<StudioSettings> = context.studioDataStore.data.map { prefs ->
        StudioSettings(
            editingMode = EditingMode.fromStorageKey(prefs[Keys.EDITING_MODE]),
            darkThemeEnabled = prefs[Keys.DARK_THEME] ?: true,
            proxyEditingEnabled = prefs[Keys.PROXY_EDITING] ?: false,
            autosaveEnabled = prefs[Keys.AUTOSAVE] ?: true,
        )
    }

    suspend fun setEditingMode(mode: EditingMode) {
        context.studioDataStore.edit { prefs ->
            prefs[Keys.EDITING_MODE] = mode.name
        }
    }

    suspend fun setDarkThemeEnabled(enabled: Boolean) {
        context.studioDataStore.edit { prefs ->
            prefs[Keys.DARK_THEME] = enabled
        }
    }

    suspend fun setProxyEditingEnabled(enabled: Boolean) {
        context.studioDataStore.edit { prefs ->
            prefs[Keys.PROXY_EDITING] = enabled
        }
    }

    suspend fun setAutosaveEnabled(enabled: Boolean) {
        context.studioDataStore.edit { prefs ->
            prefs[Keys.AUTOSAVE] = enabled
        }
    }
}
