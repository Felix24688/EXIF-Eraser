package com.example.ui

import android.app.Application
import android.content.IntentSender
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.ExifMetadataRepository
import com.example.data.OutputFolderPreferences
import com.example.data.SavedFolderConfig
import com.example.model.BatchCleanSummary
import com.example.model.CleanedPhotoResult
import com.example.model.MetadataCatalog
import com.example.model.MetadataCategory
import com.example.model.MetadataPreset
import com.example.model.OriginalDeleteOutcome
import com.example.model.PhotoMetadataItem
import com.example.model.ProcessingProgress
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class ExifEraserUiState(
    val photos: List<PhotoMetadataItem> = emptyList(),
    val selectedPhotoId: String? = null,
    val keptFieldIds: Set<String> = MetadataCatalog.defaultKeptFieldIds(),
    val expandedCategories: Set<MetadataCategory> = setOf(
        MetadataCategory.LOCATION,
        MetadataCategory.DATE_TIME,
        MetadataCategory.CAMERA
    ),
    val defaultFolder: SavedFolderConfig? = null,
    val preserveOriginalTimestamp: Boolean = true,
    val isSettingsOpen: Boolean = false,
    val isFolderPromptOpen: Boolean = false,
    val rememberPickedFolderAsDefault: Boolean = false,
    val isLoadingPhotos: Boolean = false,
    val isPreviewOpen: Boolean = false,
    val processingProgress: ProcessingProgress? = null,
    val batchSummary: BatchCleanSummary? = null,
    val showDeleteOriginalsPrompt: Boolean = false,
    val pendingDeleteIntentSender: IntentSender? = null,
    val pendingSystemDeleteCount: Int = 0,
    val pendingAlreadyDeletedSafCount: Int = 0,
    val pendingSkippedReadOnlyCount: Int = 0,
    val originalsDeletedMessage: String? = null,
    val snackbarMessage: String? = null
) {
    val selectedPhoto: PhotoMetadataItem?
        get() = photos.firstOrNull { it.id == selectedPhotoId } ?: photos.firstOrNull()

    val selectedPhotoIndex: Int
        get() {
            val current = selectedPhoto ?: return -1
            return photos.indexOfFirst { it.id == current.id }
        }

    val isAiFlagKept: Boolean
        get() = MetadataCatalog.aiFieldIds.any { it in keptFieldIds }

    val aiDetectedPhotoCount: Int
        get() = photos.count { it.hasAiFlagDetected }

    val activePreset: MetadataPreset?
        get() {
            val allNonAi = MetadataCatalog.defaultKeptFieldIds()
            val locationIds = MetadataCatalog.fieldIdsForCategory(MetadataCategory.LOCATION)
            val allIds = MetadataCatalog.allSpecs.map { it.id }.toSet()
            return when (keptFieldIds) {
                allNonAi -> MetadataPreset.DEFAULT_AI_ONLY
                allNonAi - locationIds -> MetadataPreset.AI_AND_LOCATION
                emptySet<String>() -> MetadataPreset.STRIP_ALL
                allIds -> MetadataPreset.KEEP_ALL
                else -> null
            }
        }

    fun removedSpecCountAcrossCatalog(): Int =
        MetadataCatalog.allSpecs.count { it.id !in keptFieldIds }

    fun removedCountForSelectedPhoto(): Int {
        val photo = selectedPhoto ?: return 0
        val removedPresent = photo.entries.count { it.spec.id !in keptFieldIds }
        return if (!isAiFlagKept && photo.aiEntries.isEmpty()) removedPresent + 1 else removedPresent
    }
}

class ExifEraserViewModel(application: Application) : AndroidViewModel(application) {

    private val repository = ExifMetadataRepository(application.applicationContext)
    private val folderPreferences = OutputFolderPreferences(application.applicationContext)

    private val _uiState = MutableStateFlow(ExifEraserUiState())
    val uiState: StateFlow<ExifEraserUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            folderPreferences.defaultFolderFlow.collect { savedFolder ->
                _uiState.update { it.copy(defaultFolder = savedFolder) }
            }
        }
        viewModelScope.launch {
            folderPreferences.preserveOriginalTimestampFlow.collect { preserve ->
                _uiState.update { it.copy(preserveOriginalTimestamp = preserve) }
            }
        }
    }

    fun setPreserveOriginalTimestamp(enabled: Boolean) {
        viewModelScope.launch {
            folderPreferences.setPreserveOriginalTimestamp(enabled)
            _uiState.update { it.copy(preserveOriginalTimestamp = enabled) }
        }
    }

    fun openSettings() {
        _uiState.update { it.copy(isSettingsOpen = true) }
    }

    fun closeSettings() {
        _uiState.update { it.copy(isSettingsOpen = false) }
    }

    fun setDefaultFolder(treeUri: Uri) {
        viewModelScope.launch {
            val saved = folderPreferences.saveDefaultFolder(treeUri)
            _uiState.update {
                it.copy(
                    defaultFolder = saved,
                    snackbarMessage = "Standard-Ordner gespeichert: ${saved.displayName}"
                )
            }
        }
    }

    fun clearDefaultFolder() {
        viewModelScope.launch {
            folderPreferences.clearDefaultFolder()
            _uiState.update {
                it.copy(
                    defaultFolder = null,
                    snackbarMessage = "Standard-Ordner zurückgesetzt – vor dem Speichern wird gefragt"
                )
            }
        }
    }

    fun addPhotos(uris: List<Uri>) {
        if (uris.isEmpty()) return
        val existingUris = _uiState.value.photos.map { it.uri }.toSet()
        val uniqueNewUris = uris.distinct().filter { it !in existingUris }
        if (uniqueNewUris.isEmpty()) return

        val wasEmpty = _uiState.value.photos.isEmpty()

        viewModelScope.launch {
            _uiState.update { it.copy(isLoadingPhotos = true, batchSummary = null) }
            val loaded = mutableListOf<PhotoMetadataItem>()
            var failedCount = 0

            for (uri in uniqueNewUris) {
                runCatching { repository.inspectPhoto(uri) }
                    .onSuccess { loaded.add(it) }
                    .onFailure { failedCount++ }
            }

            _uiState.update { state ->
                val merged = state.photos + loaded
                val nextSelected = state.selectedPhotoId?.takeIf { id -> merged.any { it.id == id } }
                    ?: merged.firstOrNull()?.id

                val firstLoaded = loaded.firstOrNull()
                val autoExpanded = if (wasEmpty && firstLoaded != null) {
                    val populated = firstLoaded.standardEntries.map { it.spec.category }.toSet()
                    (setOf(
                        MetadataCategory.LOCATION,
                        MetadataCategory.DATE_TIME,
                        MetadataCategory.CAMERA
                    ) + populated)
                } else {
                    state.expandedCategories
                }

                val nextKept = if (wasEmpty) {
                    MetadataCatalog.defaultKeptFieldIds()
                } else {
                    state.keptFieldIds
                }

                val message = when {
                    loaded.isNotEmpty() && failedCount == 0 ->
                        if (loaded.size == 1) "1 Foto geladen – KI-Flag zum Entfernen vorgemerkt"
                        else "${loaded.size} Fotos geladen – KI-Flag zum Entfernen vorgemerkt"
                    loaded.isNotEmpty() ->
                        "${loaded.size} Foto(s) geladen, $failedCount übersprungen"
                    else ->
                        "Ausgewählte Fotos konnten nicht gelesen werden"
                }

                state.copy(
                    photos = merged,
                    selectedPhotoId = nextSelected,
                    keptFieldIds = nextKept,
                    expandedCategories = autoExpanded,
                    isLoadingPhotos = false,
                    snackbarMessage = message
                )
            }
        }
    }

    fun selectPhoto(photoId: String) {
        _uiState.update { state ->
            if (state.photos.any { it.id == photoId }) {
                state.copy(selectedPhotoId = photoId)
            } else {
                state
            }
        }
    }

    fun selectNextPhoto() {
        _uiState.update { state ->
            if (state.photos.size <= 1) return@update state
            val nextIdx = (state.selectedPhotoIndex + 1).coerceAtMost(state.photos.lastIndex)
            state.copy(selectedPhotoId = state.photos[nextIdx].id)
        }
    }

    fun selectPreviousPhoto() {
        _uiState.update { state ->
            if (state.photos.size <= 1) return@update state
            val prevIdx = (state.selectedPhotoIndex - 1).coerceAtLeast(0)
            state.copy(selectedPhotoId = state.photos[prevIdx].id)
        }
    }

    fun removePhoto(photoId: String) {
        _uiState.update { state ->
            val remaining = state.photos.filterNot { it.id == photoId }
            val nextSelected = if (state.selectedPhotoId == photoId) {
                remaining.firstOrNull()?.id
            } else {
                state.selectedPhotoId
            }
            state.copy(
                photos = remaining,
                selectedPhotoId = nextSelected,
                isPreviewOpen = if (remaining.isEmpty()) false else state.isPreviewOpen,
                keptFieldIds = if (remaining.isEmpty()) MetadataCatalog.defaultKeptFieldIds() else state.keptFieldIds
            )
        }
    }

    fun clearAllPhotos() {
        _uiState.update { state ->
            ExifEraserUiState(
                defaultFolder = state.defaultFolder,
                preserveOriginalTimestamp = state.preserveOriginalTimestamp,
                keptFieldIds = MetadataCatalog.defaultKeptFieldIds()
            )
        }
    }

    /**
     * Called when user taps "Fertig" after successful processing:
     * clears all photos & resets the workspace back to initial clean start state.
     */
    fun finishAndReset() {
        _uiState.update { state ->
            ExifEraserUiState(
                defaultFolder = state.defaultFolder,
                preserveOriginalTimestamp = state.preserveOriginalTimestamp,
                keptFieldIds = MetadataCatalog.defaultKeptFieldIds()
            )
        }
    }

    fun toggleAiFlagMaster() {
        _uiState.update { state ->
            val aiIds = MetadataCatalog.aiFieldIds
            val nextKept = if (state.isAiFlagKept) {
                state.keptFieldIds - aiIds
            } else {
                state.keptFieldIds + aiIds
            }
            state.copy(keptFieldIds = nextKept)
        }
    }

    fun toggleField(fieldId: String) {
        _uiState.update { state ->
            val nextKept = if (fieldId in state.keptFieldIds) {
                state.keptFieldIds - fieldId
            } else {
                state.keptFieldIds + fieldId
            }
            state.copy(keptFieldIds = nextKept)
        }
    }

    fun toggleCategory(category: MetadataCategory) {
        _uiState.update { state ->
            val categoryIds = MetadataCatalog.fieldIdsForCategory(category)
            val anyKept = categoryIds.any { it in state.keptFieldIds }
            val nextKept = if (anyKept) {
                state.keptFieldIds - categoryIds
            } else {
                state.keptFieldIds + categoryIds
            }
            state.copy(keptFieldIds = nextKept)
        }
    }

    fun toggleCategoryExpanded(category: MetadataCategory) {
        _uiState.update { state ->
            val nextExpanded = if (category in state.expandedCategories) {
                state.expandedCategories - category
            } else {
                state.expandedCategories + category
            }
            state.copy(expandedCategories = nextExpanded)
        }
    }

    fun applyPreset(preset: MetadataPreset) {
        val nextKept = when (preset) {
            MetadataPreset.DEFAULT_AI_ONLY -> MetadataCatalog.defaultKeptFieldIds()
            MetadataPreset.AI_AND_LOCATION ->
                MetadataCatalog.defaultKeptFieldIds() -
                    MetadataCatalog.fieldIdsForCategory(MetadataCategory.LOCATION)
            MetadataPreset.STRIP_ALL -> emptySet()
            MetadataPreset.KEEP_ALL -> MetadataCatalog.allSpecs.map { it.id }.toSet()
        }
        _uiState.update { it.copy(keptFieldIds = nextKept) }
    }

    fun openPreview() {
        if (_uiState.value.photos.isNotEmpty()) {
            _uiState.update { it.copy(isPreviewOpen = true) }
        }
    }

    fun closePreview() {
        _uiState.update { it.copy(isPreviewOpen = false) }
    }

    /**
     * Initiates cleaning: if a default folder is configured, saves straight there;
     * otherwise prompts the user to pick a target folder first.
     */
    fun requestCleanBatch() {
        val state = _uiState.value
        if (state.photos.isEmpty() || state.processingProgress != null) return
        val folder = state.defaultFolder
        if (folder != null) {
            processBatch(
                targetFolderTreeUri = folder.treeUri,
                locationLabel = folder.displayName
            )
        } else {
            _uiState.update {
                it.copy(
                    isFolderPromptOpen = true,
                    rememberPickedFolderAsDefault = false
                )
            }
        }
    }

    fun setRememberPickedFolder(remember: Boolean) {
        _uiState.update { it.copy(rememberPickedFolderAsDefault = remember) }
    }

    fun dismissFolderPrompt() {
        _uiState.update { it.copy(isFolderPromptOpen = false) }
    }

    fun onFolderPickedForExport(treeUri: Uri) {
        val shouldRemember = _uiState.value.rememberPickedFolderAsDefault
        _uiState.update { it.copy(isFolderPromptOpen = false) }
        viewModelScope.launch {
            val label = if (shouldRemember) {
                val saved = folderPreferences.saveDefaultFolder(treeUri)
                _uiState.update { it.copy(defaultFolder = saved) }
                saved.displayName
            } else {
                OutputFolderPreferences.deriveFriendlyFolderName(treeUri)
            }
            processBatch(targetFolderTreeUri = treeUri, locationLabel = label)
        }
    }

    fun cleanToGalleryFallback() {
        _uiState.update { it.copy(isFolderPromptOpen = false) }
        processBatch(
            targetFolderTreeUri = null,
            locationLabel = "Bilder/EXIF Eraser"
        )
    }

    private fun processBatch(
        targetFolderTreeUri: Uri?,
        locationLabel: String
    ) {
        val currentState = _uiState.value
        val items = currentState.photos
        if (items.isEmpty() || currentState.processingProgress != null) return
        val keptSnapshot = currentState.keptFieldIds
        val preserveTimestampSnapshot = currentState.preserveOriginalTimestamp

        viewModelScope.launch {
            val succeeded = mutableListOf<CleanedPhotoResult>()
            var failed = 0

            items.forEachIndexed { idx, photo ->
                _uiState.update {
                    it.copy(
                        processingProgress = ProcessingProgress(
                            currentIndex = idx + 1,
                            totalCount = items.size,
                            currentFileName = photo.displayName
                        )
                    )
                }
                runCatching {
                    repository.cleanAndSavePhoto(
                        item = photo,
                        keptFieldIds = keptSnapshot,
                        targetFolderTreeUri = targetFolderTreeUri,
                        preserveOriginalTimestamp = preserveTimestampSnapshot
                    )
                }.onSuccess { result ->
                    succeeded.add(result)
                }.onFailure {
                    failed++
                }
            }

            val summary = BatchCleanSummary(
                totalRequested = items.size,
                succeeded = succeeded,
                failedCount = failed,
                totalTagsRemoved = succeeded.sumOf { it.removedEntriesCount },
                totalAiFlagsRemoved = succeeded.count { it.aiFlagStripped },
                totalTagsKept = succeeded.sumOf { it.keptEntriesCount },
                savedLocationLabel = locationLabel
            )

            _uiState.update {
                it.copy(
                    processingProgress = null,
                    batchSummary = summary,
                    showDeleteOriginalsPrompt = summary.succeeded.isNotEmpty(),
                    originalsDeletedMessage = null,
                    isPreviewOpen = false
                )
            }
        }
    }

    fun keepOriginalsAndShowResult() {
        _uiState.update {
            it.copy(
                showDeleteOriginalsPrompt = false,
                originalsDeletedMessage = null
            )
        }
    }

    fun confirmDeleteOriginals() {
        val summary = _uiState.value.batchSummary ?: return
        val urisToDelete = summary.succeeded.map { it.sourceUri }
        _uiState.update { it.copy(showDeleteOriginalsPrompt = false) }

        viewModelScope.launch {
            when (val outcome = repository.deleteOriginalPhotos(urisToDelete)) {
                is OriginalDeleteOutcome.NeedsSystemConfirmation -> {
                    _uiState.update {
                        it.copy(
                            pendingDeleteIntentSender = outcome.intentSender,
                            pendingSystemDeleteCount = outcome.mediaStoreCount,
                            pendingAlreadyDeletedSafCount = outcome.alreadyDeletedSafCount,
                            pendingSkippedReadOnlyCount = outcome.skippedReadOnlyCount
                        )
                    }
                }
                is OriginalDeleteOutcome.Deleted -> {
                    val msg = if (outcome.deletedCount == 1) {
                        "Originalbild wurde gelöscht"
                    } else {
                        "${outcome.deletedCount} Originalbilder wurden gelöscht"
                    }
                    _uiState.update {
                        it.copy(
                            originalsDeletedMessage = msg,
                            snackbarMessage = msg
                        )
                    }
                }
                is OriginalDeleteOutcome.PartiallyDeleted -> {
                    val msg = "${outcome.deletedCount} Original(e) gelöscht, ${outcome.skippedCount} nicht löschbar (Galerie-Schutz)"
                    _uiState.update {
                        it.copy(
                            originalsDeletedMessage = msg,
                            snackbarMessage = msg
                        )
                    }
                }
                is OriginalDeleteOutcome.ReadOnlyPickerBlocked -> {
                    val msg = "Android erlaubt beim Galerie-Picker kein direktes Löschen. Tipp: Nutze „Aus Dateien öffnen“ oder lösche das Original in der Galerie."
                    _uiState.update {
                        it.copy(
                            originalsDeletedMessage = msg,
                            snackbarMessage = "Original konnte über den Galerie-Picker nicht direkt gelöscht werden"
                        )
                    }
                }
                is OriginalDeleteOutcome.Failed -> {
                    _uiState.update {
                        it.copy(
                            originalsDeletedMessage = outcome.message,
                            snackbarMessage = outcome.message
                        )
                    }
                }
            }
        }
    }

    fun onSystemDeleteResult(approved: Boolean) {
        val state = _uiState.value
        val totalDeleted = if (approved) {
            state.pendingSystemDeleteCount + state.pendingAlreadyDeletedSafCount
        } else {
            state.pendingAlreadyDeletedSafCount
        }
        val skipped = state.pendingSkippedReadOnlyCount
        val msg = when {
            approved && totalDeleted > 0 && skipped == 0 ->
                if (totalDeleted == 1) "Originalbild wurde gelöscht"
                else "$totalDeleted Originalbilder wurden gelöscht"
            approved && totalDeleted > 0 ->
                "$totalDeleted Original(e) gelöscht, $skipped übersprungen"
            !approved && totalDeleted > 0 ->
                "$totalDeleted Original(e) gelöscht, übrige behalten"
            else ->
                "Originalbild(er) wurden behalten"
        }
        _uiState.update {
            it.copy(
                pendingDeleteIntentSender = null,
                pendingSystemDeleteCount = 0,
                pendingAlreadyDeletedSafCount = 0,
                pendingSkippedReadOnlyCount = 0,
                originalsDeletedMessage = msg,
                snackbarMessage = msg
            )
        }
    }

    fun dismissSummary() {
        _uiState.update {
            it.copy(
                batchSummary = null,
                showDeleteOriginalsPrompt = false,
                originalsDeletedMessage = null
            )
        }
    }

    fun clearSnackbar() {
        _uiState.update { it.copy(snackbarMessage = null) }
    }
}
