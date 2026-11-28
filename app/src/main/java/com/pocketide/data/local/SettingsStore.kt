package com.pocketide.data.local

import android.content.Context
import com.pocketide.domain.model.EditorSettings
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.json.Json

/** Persists editor preferences as a single JSON document in SharedPreferences. */
class SettingsStore(context: Context) {

    private val preferences =
        context.applicationContext.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    private val _settings = MutableStateFlow(load())
    val settings: StateFlow<EditorSettings> = _settings.asStateFlow()

    fun current(): EditorSettings = _settings.value

    fun update(transform: (EditorSettings) -> EditorSettings) {
        val updated = transform(_settings.value)
        _settings.value = updated
        preferences.edit().putString(KEY_SETTINGS, json.encodeToString(EditorSettings.serializer(), updated)).apply()
    }

    fun setFontSize(sizeSp: Float) = update { it.copy(fontSizeSp = sizeSp.coerceIn(8f, 32f)) }

    fun setTabSize(size: Int) = update { it.copy(tabSize = size.coerceIn(1, 8)) }

    fun setWordWrap(enabled: Boolean) = update { it.copy(wordWrap = enabled) }

    fun setLineNumbers(enabled: Boolean) = update { it.copy(lineNumbers = enabled) }

    fun setAutoSave(enabled: Boolean) = update { it.copy(autoSave = enabled) }

    fun setShowHiddenFiles(enabled: Boolean) = update { it.copy(showHiddenFiles = enabled) }

    fun setTheme(name: String) = update { it.copy(themeName = name) }

    fun setSoftKeyboardSuggestions(enabled: Boolean) = update { it.copy(softKeyboardSuggestions = enabled) }

    private fun load(): EditorSettings {
        val raw = preferences.getString(KEY_SETTINGS, null) ?: return EditorSettings()
        return runCatching { json.decodeFromString(EditorSettings.serializer(), raw) }
            .getOrElse { EditorSettings() }
    }

    companion object {
        const val PREFERENCES_NAME = "pocketide_settings"
        private const val KEY_SETTINGS = "editor_settings_json"
    }
}
