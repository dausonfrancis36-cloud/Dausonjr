package com.example.data.local.preferences

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.domain.model.EditingMode
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import java.io.IOException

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
        val SAVED_WATERMARK_JSON = stringPreferencesKey("saved_watermark_json")
    }

    val settingsFlow: Flow<StudioSettings> = context.studioDataStore.data
        .catch { exception ->
            if (exception is IOException) {
                emit(emptyPreferences())
            } else {
                throw exception
            }
        }
        .map { prefs ->
            StudioSettings(
                editingMode = EditingMode.fromStorageKey(prefs[Keys.EDITING_MODE]),
                darkThemeEnabled = prefs[Keys.DARK_THEME] ?: true,
                proxyEditingEnabled = prefs[Keys.PROXY_EDITING] ?: false,
                autosaveEnabled = prefs[Keys.AUTOSAVE] ?: true,
            )
        }

    suspend fun setEditingMode(mode: EditingMode): Result<Unit> = safeEdit { prefs ->
        prefs[Keys.EDITING_MODE] = mode.name
    }

    suspend fun setDarkThemeEnabled(enabled: Boolean): Result<Unit> = safeEdit { prefs ->
        prefs[Keys.DARK_THEME] = enabled
    }

    suspend fun setProxyEditingEnabled(enabled: Boolean): Result<Unit> = safeEdit { prefs ->
        prefs[Keys.PROXY_EDITING] = enabled
    }

    val savedWatermarkJsonFlow: Flow<String?> = context.studioDataStore.data
        .catch { exception ->
            if (exception is IOException) {
                emit(emptyPreferences())
            } else {
                throw exception
            }
        }
        .map { prefs -> prefs[Keys.SAVED_WATERMARK_JSON] }

    suspend fun setSavedWatermarkJson(json: String?): Result<Unit> = safeEdit { prefs ->
        if (json.isNullOrBlank()) {
            prefs.remove(Keys.SAVED_WATERMARK_JSON)
        } else {
            prefs[Keys.SAVED_WATERMARK_JSON] = json
        }
    }

    suspend fun setAutosaveEnabled(enabled: Boolean): Result<Unit> = safeEdit { prefs ->
        prefs[Keys.AUTOSAVE] = enabled
    }

    private suspend fun safeEdit(
        block: (androidx.datastore.preferences.core.MutablePreferences) -> Unit,
    ): Result<Unit> = try {
        context.studioDataStore.edit { prefs -> block(prefs) }
        Result.success(Unit)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(e)
    }
}
