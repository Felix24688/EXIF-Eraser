package com.example.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.exifEraserDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "exif_eraser_wb_prefs"
)

data class SavedFolderConfig(
    val treeUri: Uri,
    val displayName: String
)

class OutputFolderPreferences(private val context: Context) {

    private val keyFolderUri = stringPreferencesKey("default_output_folder_uri")
    private val keyFolderName = stringPreferencesKey("default_output_folder_name")
    private val keyPreserveTimestamp = booleanPreferencesKey("preserve_original_timestamp")

    val defaultFolderFlow: Flow<SavedFolderConfig?> = context.exifEraserDataStore.data.map { prefs ->
        val rawUri = prefs[keyFolderUri] ?: return@map null
        val parsed = runCatching { Uri.parse(rawUri) }.getOrNull() ?: return@map null
        val hasPermission = context.contentResolver.persistedUriPermissions.any { perm ->
            perm.uri == parsed && perm.isWritePermission
        }
        if (!hasPermission) {
            null
        } else {
            val label = prefs[keyFolderName]?.takeIf { it.isNotBlank() }
                ?: deriveFriendlyFolderName(parsed)
            SavedFolderConfig(treeUri = parsed, displayName = label)
        }
    }

    val preserveOriginalTimestampFlow: Flow<Boolean> = context.exifEraserDataStore.data.map { prefs ->
        prefs[keyPreserveTimestamp] ?: true
    }

    suspend fun setPreserveOriginalTimestamp(enabled: Boolean) {
        context.exifEraserDataStore.edit { prefs ->
            prefs[keyPreserveTimestamp] = enabled
        }
    }

    suspend fun saveDefaultFolder(treeUri: Uri): SavedFolderConfig {
        val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        runCatching {
            context.contentResolver.takePersistableUriPermission(treeUri, flags)
        }
        val friendlyName = deriveFriendlyFolderName(treeUri)
        context.exifEraserDataStore.edit { prefs ->
            prefs[keyFolderUri] = treeUri.toString()
            prefs[keyFolderName] = friendlyName
        }
        return SavedFolderConfig(treeUri = treeUri, displayName = friendlyName)
    }

    suspend fun clearDefaultFolder() {
        context.exifEraserDataStore.edit { prefs ->
            prefs.remove(keyFolderUri)
            prefs.remove(keyFolderName)
        }
    }

    companion object {
        fun deriveFriendlyFolderName(treeUri: Uri): String {
            return runCatching {
                val docId = DocumentsContract.getTreeDocumentId(treeUri)
                val cleaned = docId.substringAfter(':', docId).trim('/')
                cleaned.ifBlank { "Ausgewählter Ordner" }
            }.getOrDefault("Ausgewählter Ordner")
        }
    }
}
