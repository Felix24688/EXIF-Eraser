package com.example.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.RemoveCircle
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.R
import com.example.model.ExtractedMetadataEntry
import com.example.model.MetadataCatalog
import com.example.model.MetadataCategory
import com.example.model.PhotoMetadataItem
import com.example.ui.theme.LocalExifSemanticColors
import com.example.ui.theme.MonoValueStyle

@Composable
fun PhotoPreviewOverlay(
    photo: PhotoMetadataItem,
    photoIndex: Int,
    totalPhotos: Int,
    keptFieldIds: Set<String>,
    isAiFlagKept: Boolean,
    onClose: () -> Unit,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onToggleField: (String) -> Unit,
    onToggleAiMaster: () -> Unit,
    onCleanNow: () -> Unit,
    modifier: Modifier = Modifier
) {
    BackHandler(onBack = onClose)

    val semantic = LocalExifSemanticColors.current
    var selectedTab by remember { mutableIntStateOf(0) } // 0 = Diff, 1 = Removed, 2 = Kept
    var scale by remember(photo.id) { mutableFloatStateOf(1f) }
    var offset by remember(photo.id) { mutableStateOf(Offset.Zero) }

    val allPreviewEntries = remember(photo, isAiFlagKept) {
        buildList {
            if (photo.aiEntries.isEmpty()) {
                add(
                    ExtractedMetadataEntry(
                        spec = MetadataCatalog.specById.getValue(MetadataCatalog.FIELD_AI_IPTC),
                        displayValue = "XMP / C2PA KI-Flag Schutzregel",
                        rawHint = "KI-Flag"
                    )
                )
            } else {
                addAll(photo.aiEntries)
            }
            addAll(photo.standardEntries)
        }
    }

    val removedEntries = allPreviewEntries.filter { it.spec.id !in keptFieldIds }
    val keptEntries = allPreviewEntries.filter { it.spec.id in keptFieldIds }

    val visibleEntries = when (selectedTab) {
        1 -> removedEntries
        2 -> keptEntries
        else -> allPreviewEntries
    }

    Surface(
        modifier = modifier
            .fillMaxSize()
            .testTag("photo_preview_overlay"),
        color = MaterialTheme.colorScheme.background
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
        ) {
            // Top bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = onClose,
                    modifier = Modifier.testTag("preview_close_button")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = stringResource(R.string.preview_close_cd)
                    )
                }

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.preview_title),
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = photo.displayName,
                        style = MonoValueStyle,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                if (totalPhotos > 1) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(
                            onClick = onPrevious,
                            enabled = photoIndex > 0,
                            modifier = Modifier.testTag("preview_prev_button")
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowLeft,
                                contentDescription = stringResource(R.string.preview_prev_cd)
                            )
                        }
                        Text(
                            text = "${photoIndex + 1}/$totalPhotos",
                            style = MonoValueStyle,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        IconButton(
                            onClick = onNext,
                            enabled = photoIndex < totalPhotos - 1,
                            modifier = Modifier.testTag("preview_next_button")
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                                contentDescription = stringResource(R.string.preview_next_cd)
                            )
                        }
                    }
                }
            }

            // Zoomable Darkroom Viewport
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .aspectRatio(16f / 10f)
                    .clip(RoundedCornerShape(20.dp))
                    .background(Color(0xFF0E1319))
                    .pointerInput(photo.id) {
                        detectTransformGestures { _, pan, zoom, _ ->
                            val newScale = (scale * zoom).coerceIn(1f, 4f)
                            scale = newScale
                            offset = if (newScale > 1f) {
                                offset + pan
                            } else {
                                Offset.Zero
                            }
                        }
                    }
                    .pointerInput(photo.id) {
                        detectTapGestures(
                            onDoubleTap = {
                                if (scale > 1.05f) {
                                    scale = 1f
                                    offset = Offset.Zero
                                } else {
                                    scale = 2.4f
                                }
                            }
                        )
                    }
                    .testTag("preview_zoom_canvas"),
                contentAlignment = Alignment.Center
            ) {
                AsyncImage(
                    model = photo.uri,
                    contentDescription = stringResource(R.string.photo_thumbnail_cd, photo.displayName),
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            scaleX = scale
                            scaleY = scale
                            translationX = offset.x
                            translationY = offset.y
                        },
                    contentScale = ContentScale.Fit
                )

                // Status overlay badge
                Surface(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(10.dp),
                    shape = RoundedCornerShape(999.dp),
                    color = if (!isAiFlagKept) semantic.aiAccent else semantic.keepAccent
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.AutoAwesome,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(13.dp)
                        )
                        Text(
                            text = if (!isAiFlagKept) {
                                stringResource(R.string.preview_badge_clean)
                            } else {
                                stringResource(R.string.preview_badge_kept_ai)
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White
                        )
                    }
                }

                // Resolution + zoom hint pill
                Surface(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(10.dp),
                    shape = RoundedCornerShape(999.dp),
                    color = Color.Black.copy(alpha = 0.62f)
                ) {
                    Text(
                        text = if (scale > 1.05f) {
                            "${String.format(java.util.Locale.GERMAN, "%.1f", scale)}×"
                        } else {
                            "${photo.width}×${photo.height} • ${formatFileSize(photo.fileSizeBytes)}"
                        },
                        style = MonoValueStyle,
                        color = Color.White,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            // Before / After Counter Cards
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                DiffSummaryPill(
                    title = stringResource(R.string.preview_original_label),
                    countText = stringResource(R.string.preview_tags_count, allPreviewEntries.size),
                    containerColor = MaterialTheme.colorScheme.surfaceVariant,
                    contentColor = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f)
                )
                DiffSummaryPill(
                    title = stringResource(R.string.status_remove),
                    countText = "${removedEntries.size}",
                    containerColor = semantic.removeContainer,
                    contentColor = semantic.removeAccent,
                    modifier = Modifier.weight(1f)
                )
                DiffSummaryPill(
                    title = stringResource(R.string.preview_result_label),
                    countText = stringResource(R.string.preview_tags_count, keptEntries.size),
                    containerColor = semantic.keepContainer,
                    contentColor = semantic.keepAccent,
                    modifier = Modifier.weight(1f)
                )
            }

            Spacer(modifier = Modifier.height(12.dp))

            // Segmented Filter Tabs
            val tabs = listOf(
                stringResource(R.string.preview_tab_diff),
                stringResource(R.string.preview_tab_removed),
                stringResource(R.string.preview_tab_after)
            )
            SingleChoiceSegmentedButtonRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
            ) {
                tabs.forEachIndexed { idx, label ->
                    SegmentedButton(
                        selected = selectedTab == idx,
                        onClick = { selectedTab = idx },
                        shape = SegmentedButtonDefaults.itemShape(index = idx, count = tabs.size),
                        modifier = Modifier.testTag("preview_tab_$idx")
                    ) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            // Scrollable Metadata Diff List
            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (visibleEntries.isEmpty()) {
                    item {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 32.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = if (selectedTab == 1) {
                                    stringResource(R.string.preview_nothing_removed)
                                } else {
                                    stringResource(R.string.preview_nothing_kept)
                                },
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                } else {
                    items(visibleEntries, key = { "${it.spec.id}_${it.displayValue}" }) { entry ->
                        val isKept = entry.spec.id in keptFieldIds
                        PreviewDiffRow(
                            entry = entry,
                            isKept = isKept,
                            onToggle = {
                                if (entry.spec.category == MetadataCategory.AI_FLAG && photo.aiEntries.isEmpty()) {
                                    onToggleAiMaster()
                                } else {
                                    onToggleField(entry.spec.id)
                                }
                            }
                        )
                    }
                }
            }

            HorizontalDivider(color = semantic.subtleDivider)

            // Bottom Clean CTA right from Preview
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Button(
                    onClick = onCleanNow,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(60.dp)
                        .testTag("preview_clean_button"),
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
                    Text(
                        text = if (totalPhotos > 1) {
                            stringResource(R.string.action_clean_batch, totalPhotos)
                        } else {
                            stringResource(R.string.action_clean_single)
                        },
                        style = MaterialTheme.typography.titleMedium
                    )
                }
            }
        }
    }
}

@Composable
private fun DiffSummaryPill(
    title: String,
    countText: String,
    containerColor: Color,
    contentColor: Color,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(14.dp),
        color = containerColor
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.labelSmall,
                color = contentColor.copy(alpha = 0.8f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = countText,
                style = MaterialTheme.typography.titleMedium,
                color = contentColor,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun PreviewDiffRow(
    entry: ExtractedMetadataEntry,
    isKept: Boolean,
    onToggle: () -> Unit
) {
    val semantic = LocalExifSemanticColors.current
    val isAi = entry.spec.category == MetadataCategory.AI_FLAG

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = when {
            isAi && !isKept -> semantic.aiCardBackground
            !isKept -> semantic.removeContainer.copy(alpha = 0.55f)
            else -> MaterialTheme.colorScheme.surface
        },
        border = BorderStroke(
            width = 1.dp,
            color = when {
                isAi && !isKept -> semantic.aiAccent
                !isKept -> semantic.removeAccent.copy(alpha = 0.4f)
                else -> MaterialTheme.colorScheme.outlineVariant
            }
        )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onToggle)
                .padding(start = 12.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = if (isKept) Icons.Rounded.CheckCircle else Icons.Rounded.RemoveCircle,
                contentDescription = null,
                tint = if (isKept) semantic.keepAccent else if (isAi) semantic.aiAccent else semantic.removeAccent,
                modifier = Modifier.size(20.dp)
            )
            Spacer(modifier = Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = entry.spec.labelDe,
                    style = MaterialTheme.typography.labelMedium,
                    color = if (isAi && !isKept) semantic.aiCardContent else MaterialTheme.colorScheme.onSurface,
                    textDecoration = if (!isKept) TextDecoration.LineThrough else TextDecoration.None
                )
                Text(
                    text = entry.displayValue,
                    style = MonoValueStyle,
                    color = when {
                        isAi && !isKept -> semantic.aiAccent
                        !isKept -> semantic.removeAccent
                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    textDecoration = if (!isKept) TextDecoration.LineThrough else TextDecoration.None
                )
            }
            Checkbox(
                checked = isKept,
                onCheckedChange = { onToggle() },
                colors = CheckboxDefaults.colors(
                    checkedColor = semantic.keepAccent,
                    uncheckedColor = if (isAi) semantic.aiAccent else semantic.removeAccent,
                    checkmarkColor = Color.White
                )
            )
        }
    }
}
