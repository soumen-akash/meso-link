package app.reeldrop.data

import android.content.Context
import app.reeldrop.domain.model.AppSettings
import app.reeldrop.domain.model.StorageLocationType
import app.reeldrop.domain.model.ThemePreference
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

class SettingsRepository(context: Context) {

    private val prefs = context.getSharedPreferences("reeldrop_settings", Context.MODE_PRIVATE)

    private val _settings = MutableStateFlow(readSettings())
    val settings: StateFlow<AppSettings> = _settings.asStateFlow()

    private fun readSettings(): AppSettings {
        val themeName = prefs.getString("theme", ThemePreference.SYSTEM.name)
        val storageName = prefs.getString("storage", StorageLocationType.DOWNLOADS.name)
        return AppSettings(
            themePreference = runCatching { ThemePreference.valueOf(themeName ?: "") }.getOrDefault(ThemePreference.SYSTEM),
            defaultStorageType = runCatching { StorageLocationType.valueOf(storageName ?: "") }.getOrDefault(StorageLocationType.DOWNLOADS),
            customTreeUri = prefs.getString("custom_tree_uri", null),
            customFolderName = prefs.getString("custom_folder_name", null),
            autoDetectClipboard = prefs.getBoolean("auto_clipboard", true),
            embedAudioArtwork = prefs.getBoolean("embed_artwork", true),
            instantDownload = prefs.getBoolean("instant_download", false)
        )
    }

    fun update(transform: (AppSettings) -> AppSettings) {
        val next = transform(_settings.value)
        _settings.value = next
        prefs.edit()
            .putString("theme", next.themePreference.name)
            .putString("storage", next.defaultStorageType.name)
            .putString("custom_tree_uri", next.customTreeUri)
            .putString("custom_folder_name", next.customFolderName)
            .putBoolean("auto_clipboard", next.autoDetectClipboard)
            .putBoolean("embed_artwork", next.embedAudioArtwork)
            .putBoolean("instant_download", next.instantDownload)
            .apply()
    }
}
