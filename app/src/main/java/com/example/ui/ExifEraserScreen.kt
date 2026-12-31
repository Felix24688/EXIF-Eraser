package com.example.ui

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AddPhotoAlternate
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.example.R
import com.example.model.CleanedPhotoResult
import com.example.model.MetadataCatalog
import com.example.model.PhotoMetadataItem
import com.example.ui.components.AiFlagTopCard
import com.example.ui.components.BatchFilmstripRow
import com.example.ui.components.BatchProcessingDialog
import com.example.ui.components.BatchResultSheet
import com.example.ui.components.DeleteOriginalDialog
import com.example.ui.components.EmptyStateView
import com.example.ui.components.FolderChoiceDialog
import com.example.ui.components.MetadataCategoryCard
import com.example.ui.components.PhotoPreviewOverlay
import com.example.ui.components.QuickPresetRow
import com.example.ui.components.SelectedPhotoBannerCard
import com.example.ui.components.SettingsSheet
import com.example.ui.components.formatFileSize
import com.example.ui.theme.HeroBannerMatch
import com.example.ui.theme.LocalExifSemanticColors
import com.example.ui.theme.MonoValueStyle

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExifEraserScreen(
    viewModel: ExifEraserViewModel,
    modifier: Modifier = Modifier
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }
    val semantic = LocalExifSemanticColors.current

    // Zero-permission Android Photo Picker (single or multi-select batch)
    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(maxItems = 30),
        onResult = { uris ->
            if (uris.isNotEmpty()) {
                viewModel.addPhotos(uris)
            }
        }
    )

    // Zero-permission Storage Access Framework document picker for raw image files
    val filePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments(),
        onResult = { uris ->
            if (uris.isNotEmpty()) {
                viewModel.addPhotos(uris)
            }
        }
    )

    // Zero-permission SAF folder picker for setting the persistent default output folder
    val defaultFolderPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree(),
        onResult = { treeUri ->
            treeUri?.let { viewModel.setDefaultFolder(it) }
        }
    )

    // Zero-permission SAF folder picker when prompted during export
    val exportFolderPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree(),
        onResult = { treeUri ->
            treeUri?.let { viewModel.onFolderPickedForExport(it) }
        }
    )

    // Official Android Scoped Storage system confirmation dialog for deleting original MediaStore photos
    val deleteOriginalIntentLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartIntentSenderForResult(),
        onResult = { result ->
            viewModel.onSystemDeleteResult(result.resultCode == Activity.RESULT_OK)
        }
    )

    LaunchedEffect(uiState.pendingDeleteIntentSender) {
        val sender = uiState.pendingDeleteIntentSender
        if (sender != null) {
            runCatching {
                deleteOriginalIntentLauncher.launch(IntentSenderRequest.Builder(sender).build())
            }.onFailure {
                viewModel.onSystemDeleteResult(approved = false)
            }
        }
    }

    val launchPhotoPicker = {
        photoPickerLauncher.launch(
            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
        )
    }

    val launchFilePicker = {
        filePickerLauncher.launch(arrayOf("image/*"))
    }

    LaunchedEffect(uiState.snackbarMessage) {
        val msg = uiState.snackbarMessage
        if (msg != null) {
            snackbarHostState.showSnackbar(msg)
            viewModel.clearSnackbar()
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(
                        MaterialTheme.colorScheme.background,
                        MaterialTheme.colorScheme.surfaceContainerLow
                    )
                )
            )
    ) {
        Scaffold(
            modifier = Modifier.fillMaxSize(),
            containerColor = Color.Transparent,
            contentWindowInsets = WindowInsets.safeDrawing,
            snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
            topBar = {
                TopAppBar(
                    title = {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Surface(
                                modifier = Modifier.size(38.dp),
                                shape = RoundedCornerShape(10.dp),
                                color = HeroBannerMatch,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                            ) {
                                AsyncImage(
                                    model = R.drawable.logo_worldbereiser_mark_alpha,
                                    contentDescription = stringResource(R.string.logo_worldbereiser_cd),
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .padding(4.dp),
                                    contentScale = ContentScale.Fit
                                )
                            }
                            Column {
                                Text(
                                    text = stringResource(R.string.app_header_title),
                                    style = MaterialTheme.typography.titleMedium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.testTag("app_header_title")
                                )
                                Text(
                                    text = if (uiState.photos.isEmpty()) {
                                        stringResource(R.string.app_tagline)
                                    } else if (uiState.photos.size == 1) {
                                        stringResource(R.string.batch_counter_single)
                                    } else {
                                        stringResource(R.string.batch_counter_plural, uiState.photos.size)
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    },
                    actions = {
                        if (uiState.photos.isNotEmpty()) {
                            IconButton(
                                onClick = launchPhotoPicker,
                                modifier = Modifier.testTag("top_add_photos_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.AddPhotoAlternate,
                                    contentDescription = stringResource(R.string.action_add_more)
                                )
                            }
                            IconButton(
                                onClick = { viewModel.clearAllPhotos() },
                                modifier = Modifier.testTag("top_clear_batch_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Close,
                                    contentDescription = stringResource(R.string.action_clear_batch)
                                )
                            }
                        }
                        IconButton(
                            onClick = { viewModel.openSettings() },
                            modifier = Modifier.testTag("top_settings_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Settings,
                                contentDescription = stringResource(R.string.settings_open_cd)
                            )
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = Color.Transparent,
                        scrolledContainerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.94f)
                    )
                )
            },
            bottomBar = {
                if (uiState.photos.isNotEmpty()) {
                    StickyCleanActionBar(
                        photoCount = uiState.photos.size,
                        removedRulesCount = uiState.removedSpecCountAcrossCatalog(),
                        isAiFlagRemoved = !uiState.isAiFlagKept,
                        onOpenPreview = { viewModel.openPreview() },
                        onCleanBatch = { viewModel.requestCleanBatch() }
                    )
                }
            }
        ) { innerPadding ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                val activePhoto = uiState.selectedPhoto

                if (uiState.photos.isEmpty() && !uiState.isLoadingPhotos) {
                    EmptyStateView(
                        onPickPhotos = launchPhotoPicker,
                        onPickFiles = launchFilePicker
                    )
                } else if (activePhoto != null) {
                    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                        val isExpanded = maxWidth >= 840.dp
                        if (isExpanded) {
                            ExpandedBatchWorkspace(
                                uiState = uiState,
                                activePhoto = activePhoto,
                                viewModel = viewModel,
                                onAddMorePhotos = launchPhotoPicker
                            )
                        } else {
                            CompactBatchWorkspace(
                                uiState = uiState,
                                activePhoto = activePhoto,
                                viewModel = viewModel,
                                onAddMorePhotos = launchPhotoPicker
                            )
                        }
                    }
                }

                // Subtle loading overlay when inspecting newly picked photos
                AnimatedVisibility(
                    visible = uiState.isLoadingPhotos,
                    enter = fadeIn(),
                    exit = fadeOut(),
                    modifier = Modifier.align(Alignment.Center)
                ) {
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = MaterialTheme.colorScheme.surface,
                        shadowElevation = 8.dp,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 20.dp, vertical = 16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(22.dp),
                                strokeWidth = 2.5.dp
                            )
                            Text(
                                text = stringResource(R.string.loading_metadata),
                                style = MaterialTheme.typography.bodyMedium
                            )
                        }
                    }
                }
            }
        }

        // Fullscreen Preview & Before/After Metadata Comparison Overlay
        val previewPhoto = uiState.selectedPhoto
        AnimatedVisibility(
            visible = uiState.isPreviewOpen && previewPhoto != null,
            enter = fadeIn(),
            exit = fadeOut()
        ) {
            if (previewPhoto != null) {
                PhotoPreviewOverlay(
                    photo = previewPhoto,
                    photoIndex = uiState.selectedPhotoIndex,
                    totalPhotos = uiState.photos.size,
                    keptFieldIds = uiState.keptFieldIds,
                    isAiFlagKept = uiState.isAiFlagKept,
                    onClose = { viewModel.closePreview() },
                    onPrevious = { viewModel.selectPreviousPhoto() },
                    onNext = { viewModel.selectNextPhoto() },
                    onToggleField = { viewModel.toggleField(it) },
                    onToggleAiMaster = { viewModel.toggleAiFlagMaster() },
                    onCleanNow = { viewModel.requestCleanBatch() }
                )
            }
        }

        // Settings Menu Sheet (Default Output Folder + Timestamp + Naming Info)
        if (uiState.isSettingsOpen) {
            SettingsSheet(
                defaultFolder = uiState.defaultFolder,
                preserveOriginalTimestamp = uiState.preserveOriginalTimestamp,
                onTogglePreserveTimestamp = { viewModel.setPreserveOriginalTimestamp(it) },
                onChooseFolder = { defaultFolderPickerLauncher.launch(null) },
                onClearFolder = { viewModel.clearDefaultFolder() },
                onDismiss = { viewModel.closeSettings() }
            )
        }

        // Folder Choice Prompt (when no default output folder is configured)
        if (uiState.isFolderPromptOpen) {
            FolderChoiceDialog(
                rememberAsDefault = uiState.rememberPickedFolderAsDefault,
                onRememberChange = { viewModel.setRememberPickedFolder(it) },
                onPickFolder = { exportFolderPickerLauncher.launch(null) },
                onSaveToGallery = { viewModel.cleanToGalleryFallback() },
                onDismiss = { viewModel.dismissFolderPrompt() }
            )
        }

        // Batch Processing Progress Dialog
        uiState.processingProgress?.let { progress ->
            BatchProcessingDialog(progress = progress)
        }

        // Ask whether to delete original photo(s) right after successful copy creation
        val summaryForDelete = uiState.batchSummary
        if (uiState.showDeleteOriginalsPrompt && summaryForDelete != null && summaryForDelete.succeeded.isNotEmpty()) {
            DeleteOriginalDialog(
                photoCount = summaryForDelete.succeeded.size,
                onDeleteOriginals = { viewModel.confirmDeleteOriginals() },
                onKeepOriginals = { viewModel.keepOriginalsAndShowResult() }
            )
        }

        // Batch Completion Summary Sheet (shown once delete prompt & system confirmation finish)
        val completedSummary = uiState.batchSummary
        if (completedSummary != null && !uiState.showDeleteOriginalsPrompt && uiState.pendingDeleteIntentSender == null) {
            BatchResultSheet(
                summary = completedSummary,
                originalsDeletedMessage = uiState.originalsDeletedMessage,
                onShare = {
                    shareCleanedPhotos(context, completedSummary.succeeded)
                },
                onPickNew = {
                    viewModel.finishAndReset()
                    launchPhotoPicker()
                },
                onDoneReset = { viewModel.finishAndReset() },
                onDismiss = { viewModel.dismissSummary() }
            )
        }
    }
}

@Composable
private fun CompactBatchWorkspace(
    uiState: ExifEraserUiState,
    activePhoto: PhotoMetadataItem,
    viewModel: ExifEraserViewModel,
    onAddMorePhotos: () -> Unit
) {
    Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
        LazyColumn(
            modifier = Modifier
                .widthIn(max = 660.dp)
                .fillMaxSize()
                .testTag("metadata_checklist_column"),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // 1. Selected Photo Banner with quick Preview CTA
            item(key = "selected_photo_banner") {
                SelectedPhotoBannerCard(
                    photo = activePhoto,
                    isAiFlagKept = uiState.isAiFlagKept,
                    removedCountForPhoto = uiState.removedCountForSelectedPhoto(),
                    onOpenPreview = { viewModel.openPreview() },
                    onRemoveCurrentPhoto = { viewModel.removePhoto(activePhoto.id) }
                )
            }

            // 2. Batch Filmstrip (always offers quick "+ Foto" to build a batch)
            item(key = "batch_filmstrip") {
                BatchFilmstripRow(
                    photos = uiState.photos,
                    selectedPhotoId = activePhoto.id,
                    onSelectPhoto = { viewModel.selectPhoto(it) },
                    onAddMorePhotos = onAddMorePhotos
                )
            }

            // 3. Quick Presets & Clear Legend
            item(key = "quick_presets") {
                QuickPresetRow(
                    activePreset = uiState.activePreset,
                    onSelectPreset = { viewModel.applyPreset(it) }
                )
            }

            // 4. KI-Flag ALWAYS AT THE VERY TOP of the metadata overview!
            item(key = "ai_flag_pinned_top") {
                AiFlagTopCard(
                    photo = activePhoto,
                    totalPhotos = uiState.photos.size,
                    aiDetectedBatchCount = uiState.aiDetectedPhotoCount,
                    keptFieldIds = uiState.keptFieldIds,
                    onToggleMaster = { viewModel.toggleAiFlagMaster() },
                    onToggleSubField = { viewModel.toggleField(it) }
                )
            }

            // 5. Ordered Relevant Metadata Categories:
            //    Aufnahmeort -> Datum & Zeit -> Kamera & Objektiv -> Belichtung -> Software & Autor -> Bild & Technik
            items(
                items = MetadataCatalog.standardCategories,
                key = { it.name }
            ) { category ->
                MetadataCategoryCard(
                    category = category,
                    photo = activePhoto,
                    isBatchMode = uiState.photos.size > 1,
                    keptFieldIds = uiState.keptFieldIds,
                    isExpanded = category in uiState.expandedCategories,
                    onToggleCategory = { viewModel.toggleCategory(category) },
                    onToggleExpand = { viewModel.toggleCategoryExpanded(category) },
                    onToggleField = { viewModel.toggleField(it) }
                )
            }

            item(key = "bottom_spacer") {
                Spacer(modifier = Modifier.height(12.dp))
            }
        }
    }
}

@Composable
private fun ExpandedBatchWorkspace(
    uiState: ExifEraserUiState,
    activePhoto: PhotoMetadataItem,
    viewModel: ExifEraserViewModel,
    onAddMorePhotos: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 20.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(20.dp)
    ) {
        // Left supporting pane: Live visual photo preview + Batch filmstrip
        Column(
            modifier = Modifier
                .weight(0.42f)
                .fillMaxHeight(),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(22.dp),
                color = Color(0xFF0E1319),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(4f / 3f)
                    .clickable { viewModel.openPreview() }
            ) {
                Box(modifier = Modifier.fillMaxSize()) {
                    AsyncImage(
                        model = activePhoto.uri,
                        contentDescription = stringResource(R.string.photo_thumbnail_cd, activePhoto.displayName),
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Fit
                    )
                    Surface(
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(12.dp),
                        shape = RoundedCornerShape(999.dp),
                        color = Color.Black.copy(alpha = 0.65f)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Visibility,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(15.dp)
                            )
                            Text(
                                text = stringResource(R.string.action_preview),
                                style = MaterialTheme.typography.labelSmall,
                                color = Color.White
                            )
                        }
                    }
                }
            }

            Text(
                text = activePhoto.displayName,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = "${activePhoto.width} × ${activePhoto.height} • ${formatFileSize(activePhoto.fileSizeBytes)}",
                style = MonoValueStyle,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            BatchFilmstripRow(
                photos = uiState.photos,
                selectedPhotoId = activePhoto.id,
                onSelectPhoto = { viewModel.selectPhoto(it) },
                onAddMorePhotos = onAddMorePhotos
            )
        }

        // Right primary pane: Presets + KI-Flag at top + Categorized Checklist
        LazyColumn(
            modifier = Modifier
                .weight(0.58f)
                .fillMaxHeight()
                .testTag("metadata_checklist_column"),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            contentPadding = PaddingValues(bottom = 16.dp)
        ) {
            item(key = "quick_presets_expanded") {
                QuickPresetRow(
                    activePreset = uiState.activePreset,
                    onSelectPreset = { viewModel.applyPreset(it) }
                )
            }

            item(key = "ai_flag_pinned_top_expanded") {
                AiFlagTopCard(
                    photo = activePhoto,
                    totalPhotos = uiState.photos.size,
                    aiDetectedBatchCount = uiState.aiDetectedPhotoCount,
                    keptFieldIds = uiState.keptFieldIds,
                    onToggleMaster = { viewModel.toggleAiFlagMaster() },
                    onToggleSubField = { viewModel.toggleField(it) }
                )
            }

            items(
                items = MetadataCatalog.standardCategories,
                key = { it.name }
            ) { category ->
                MetadataCategoryCard(
                    category = category,
                    photo = activePhoto,
                    isBatchMode = uiState.photos.size > 1,
                    keptFieldIds = uiState.keptFieldIds,
                    isExpanded = category in uiState.expandedCategories,
                    onToggleCategory = { viewModel.toggleCategory(category) },
                    onToggleExpand = { viewModel.toggleCategoryExpanded(category) },
                    onToggleField = { viewModel.toggleField(it) }
                )
            }
        }
    }
}

@Composable
private fun StickyCleanActionBar(
    photoCount: Int,
    removedRulesCount: Int,
    isAiFlagRemoved: Boolean,
    onOpenPreview: () -> Unit,
    onCleanBatch: () -> Unit
) {
    val semantic = LocalExifSemanticColors.current

    Surface(
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 3.dp,
        shadowElevation = 8.dp
    ) {
        Column(modifier = Modifier.navigationBarsPadding()) {
            HorizontalDivider(color = semantic.subtleDivider)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Surface(
                    onClick = onOpenPreview,
                    modifier = Modifier
                        .height(60.dp)
                        .testTag("bottom_preview_button"),
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                ) {
                    Box(
                        modifier = Modifier.padding(horizontal = 18.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Visibility,
                            contentDescription = stringResource(R.string.action_preview),
                            tint = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.size(24.dp)
                        )
                    }
                }

                Button(
                    onClick = onCleanBatch,
                    modifier = Modifier
                        .weight(1f)
                        .height(60.dp)
                        .testTag("clean_and_save_button"),
                    shape = RoundedCornerShape(16.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary
                    )
                ) {
                    Icon(
                        imageVector = Icons.Rounded.CleaningServices,
                        contentDescription = null,
                        modifier = Modifier.size(22.dp)
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Column(horizontalAlignment = Alignment.Start) {
                        Text(
                            text = if (photoCount > 1) {
                                stringResource(R.string.action_clean_batch, photoCount)
                            } else {
                                stringResource(R.string.action_clean_single)
                            },
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        val sub = when {
                            removedRulesCount == 0 -> stringResource(R.string.summary_bar_keeping_all)
                            isAiFlagRemoved && removedRulesCount == MetadataCatalog.aiFieldIds.size ->
                                "KI-Flag wird entfernt • Rest bleibt"
                            else -> stringResource(R.string.summary_bar_removing, removedRulesCount)
                        }
                        Text(
                            text = sub,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.85f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}

private fun shareCleanedPhotos(context: Context, results: List<CleanedPhotoResult>) {
    if (results.isEmpty()) return
    val shareIntent = if (results.size == 1) {
        Intent(Intent.ACTION_SEND).apply {
            type = "image/*"
            putExtra(Intent.EXTRA_STREAM, results.first().shareUri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    } else {
        val uris = ArrayList<Uri>(results.map { it.shareUri })
        Intent(Intent.ACTION_SEND_MULTIPLE).apply {
            type = "image/*"
            putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }
    val chooser = Intent.createChooser(shareIntent, context.getString(R.string.action_share_cleaned))
    context.startActivity(chooser)
}
