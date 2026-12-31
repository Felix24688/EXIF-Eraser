package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AspectRatio
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.EditNote
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TriStateCheckbox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.model.ExtractedMetadataEntry
import com.example.model.MetadataCatalog
import com.example.model.MetadataCategory
import com.example.model.PhotoMetadataItem
import com.example.ui.theme.LocalExifSemanticColors
import com.example.ui.theme.MonoValueStyle

@Composable
fun AiFlagTopCard(
    photo: PhotoMetadataItem,
    totalPhotos: Int,
    aiDetectedBatchCount: Int,
    keptFieldIds: Set<String>,
    onToggleMaster: () -> Unit,
    onToggleSubField: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val semantic = LocalExifSemanticColors.current
    val aiSpecs = MetadataCatalog.allSpecs.filter { it.category == MetadataCategory.AI_FLAG }
    val keptCount = aiSpecs.count { it.id in keptFieldIds }
    val toggleState = when (keptCount) {
        0 -> ToggleableState.Off
        aiSpecs.size -> ToggleableState.On
        else -> ToggleableState.Indeterminate
    }
    val isRemovingAllAi = toggleState == ToggleableState.Off

    val accentColor by animateColorAsState(
        targetValue = if (isRemovingAllAi) semantic.aiAccent else semantic.keepAccent,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "aiAccentColor"
    )

    val subtitleText = when {
        totalPhotos > 1 && aiDetectedBatchCount > 0 ->
            stringResource(R.string.ai_flag_subtitle_batch_detected, aiDetectedBatchCount, totalPhotos)
        photo.hasAiFlagDetected ->
            stringResource(R.string.ai_flag_subtitle_detected)
        else ->
            stringResource(R.string.ai_flag_subtitle_not_detected)
    }

    val statusLabel = when (toggleState) {
        ToggleableState.Off -> stringResource(R.string.status_remove)
        ToggleableState.On -> stringResource(R.string.status_keep)
        ToggleableState.Indeterminate -> stringResource(R.string.status_partial)
    }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .testTag("ai_flag_top_card"),
        shape = RoundedCornerShape(20.dp),
        color = semantic.aiCardBackground,
        border = BorderStroke(1.5.dp, accentColor.copy(alpha = 0.7f)),
        shadowElevation = 4.dp
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(accentColor.copy(alpha = 0.18f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.AutoAwesome,
                        contentDescription = null,
                        tint = accentColor,
                        modifier = Modifier.size(22.dp)
                    )
                }

                Spacer(modifier = Modifier.width(12.dp))

                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.ai_flag_title),
                            style = MaterialTheme.typography.titleMedium,
                            color = semantic.aiCardContent,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                    }
                    Spacer(modifier = Modifier.height(4.dp))
                    StatusPill(
                        label = statusLabel,
                        containerColor = accentColor.copy(alpha = 0.22f),
                        contentColor = accentColor
                    )
                }

                val masterCd = stringResource(R.string.ai_flag_checkbox_cd)
                TriStateCheckbox(
                    state = toggleState,
                    onClick = onToggleMaster,
                    modifier = Modifier
                        .testTag("ai_flag_master_checkbox")
                        .semantics { contentDescription = masterCd },
                    colors = CheckboxDefaults.colors(
                        checkedColor = semantic.keepAccent,
                        uncheckedColor = semantic.aiAccent,
                        checkmarkColor = semantic.aiCardBackground
                    )
                )
            }

            Spacer(modifier = Modifier.height(10.dp))

            Text(
                text = subtitleText,
                style = MaterialTheme.typography.bodySmall,
                color = semantic.aiCardMuted
            )

            Spacer(modifier = Modifier.height(12.dp))

            Surface(
                shape = RoundedCornerShape(14.dp),
                color = semantic.aiCardSurface
            ) {
                Column(modifier = Modifier.padding(vertical = 4.dp)) {
                    val detectedBySpec = photo.aiEntries.associateBy { it.spec.id }
                    aiSpecs.forEachIndexed { index, spec ->
                        val detected = detectedBySpec[spec.id]
                        val isKept = spec.id in keptFieldIds
                        AiSubFlagRow(
                            label = spec.labelDe,
                            value = detected?.displayValue ?: if (spec.id == MetadataCatalog.FIELD_AI_IPTC) {
                                "Nicht im Foto erkannt (XMP-Schutz aktiv)"
                            } else {
                                "Nicht im Foto erkannt"
                            },
                            isDetected = detected != null,
                            isKept = isKept,
                            onToggle = { onToggleSubField(spec.id) },
                            testTag = "ai_subflag_${spec.id}"
                        )
                        if (index < aiSpecs.lastIndex) {
                            HorizontalDivider(
                                modifier = Modifier.padding(horizontal = 12.dp),
                                color = semantic.aiCardContent.copy(alpha = 0.08f)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AiSubFlagRow(
    label: String,
    value: String,
    isDetected: Boolean,
    isKept: Boolean,
    onToggle: () -> Unit,
    testTag: String
) {
    val semantic = LocalExifSemanticColors.current
    val tagCd = stringResource(R.string.tag_checkbox_cd, label)

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onToggle)
            .padding(start = 12.dp, end = 4.dp, top = 6.dp, bottom = 6.dp)
            .testTag(testTag),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(8.dp)
                .clip(CircleShape)
                .background(
                    when {
                        !isKept && isDetected -> semantic.aiAccent
                        !isKept -> semantic.aiAccent.copy(alpha = 0.5f)
                        else -> semantic.keepAccent
                    }
                )
        )
        Spacer(modifier = Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = semantic.aiCardContent.copy(alpha = if (isDetected) 1f else 0.78f),
                textDecoration = if (!isKept) TextDecoration.LineThrough else TextDecoration.None
            )
            Text(
                text = value,
                style = MonoValueStyle,
                color = if (isDetected) semantic.aiAccent else semantic.aiCardMuted.copy(alpha = 0.7f),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                textDecoration = if (!isKept && isDetected) TextDecoration.LineThrough else TextDecoration.None
            )
        }
        Checkbox(
            checked = isKept,
            onCheckedChange = { onToggle() },
            modifier = Modifier.semantics { contentDescription = tagCd },
            colors = CheckboxDefaults.colors(
                checkedColor = semantic.keepAccent,
                uncheckedColor = semantic.aiAccent.copy(alpha = 0.85f),
                checkmarkColor = semantic.aiCardBackground
            )
        )
    }
}

@Composable
fun MetadataCategoryCard(
    category: MetadataCategory,
    photo: PhotoMetadataItem,
    isBatchMode: Boolean,
    keptFieldIds: Set<String>,
    isExpanded: Boolean,
    onToggleCategory: () -> Unit,
    onToggleExpand: () -> Unit,
    onToggleField: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val semantic = LocalExifSemanticColors.current
    val categorySpecs = MetadataCatalog.allSpecs.filter { it.category == category }
    val detectedEntries = photo.entriesFor(category)
    val detectedMap = detectedEntries.associateBy { it.spec.id }

    val keptInCat = categorySpecs.count { it.id in keptFieldIds }
    val toggleState = when (keptInCat) {
        0 -> ToggleableState.Off
        categorySpecs.size -> ToggleableState.On
        else -> ToggleableState.Indeterminate
    }

    val statusText = when (toggleState) {
        ToggleableState.On -> stringResource(R.string.status_keep)
        ToggleableState.Off -> stringResource(R.string.status_remove)
        ToggleableState.Indeterminate -> stringResource(R.string.status_partial)
    }

    val statusContainerColor = when (toggleState) {
        ToggleableState.On -> semantic.keepContainer
        ToggleableState.Off -> semantic.removeContainer
        ToggleableState.Indeterminate -> MaterialTheme.colorScheme.surfaceVariant
    }

    val statusContentColor = when (toggleState) {
        ToggleableState.On -> semantic.keepAccent
        ToggleableState.Off -> semantic.removeAccent
        ToggleableState.Indeterminate -> MaterialTheme.colorScheme.onSurfaceVariant
    }

    val categoryTitle = categoryTitle(category)
    val categoryIcon = categoryIcon(category)

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .testTag("category_card_${category.name.lowercase()}"),
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(
            width = 1.dp,
            color = if (toggleState == ToggleableState.Off) {
                semantic.removeAccent.copy(alpha = 0.45f)
            } else {
                MaterialTheme.colorScheme.outlineVariant
            }
        ),
        tonalElevation = 1.dp
    ) {
        Column {
            // Header row
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onToggleExpand)
                    .padding(start = 14.dp, end = 6.dp, top = 10.dp, bottom = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(RoundedCornerShape(11.dp))
                        .background(
                            if (toggleState == ToggleableState.Off) semantic.removeContainer
                            else MaterialTheme.colorScheme.surfaceVariant
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = categoryIcon,
                        contentDescription = null,
                        tint = if (toggleState == ToggleableState.Off) semantic.removeAccent
                        else MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.size(20.dp)
                    )
                }

                Spacer(modifier = Modifier.width(12.dp))

                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = categoryTitle,
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        if (detectedEntries.isNotEmpty()) {
                            Text(
                                text = "${detectedEntries.size}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.surfaceVariant)
                                    .padding(horizontal = 7.dp, vertical = 2.dp)
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(3.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        StatusPill(
                            label = statusText,
                            containerColor = statusContainerColor,
                            contentColor = statusContentColor
                        )
                        if (detectedEntries.isEmpty()) {
                            Text(
                                text = stringResource(R.string.category_empty_hint),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }

                val catCheckboxCd = stringResource(R.string.category_checkbox_cd, categoryTitle)
                TriStateCheckbox(
                    state = toggleState,
                    onClick = onToggleCategory,
                    modifier = Modifier
                        .testTag("category_checkbox_${category.name.lowercase()}")
                        .semantics { contentDescription = catCheckboxCd },
                    colors = CheckboxDefaults.colors(
                        checkedColor = semantic.keepAccent,
                        uncheckedColor = semantic.removeAccent,
                        checkmarkColor = Color.White
                    )
                )

                val expandCd = stringResource(R.string.category_expand_cd, categoryTitle)
                IconButton(
                    onClick = onToggleExpand,
                    modifier = Modifier.semantics { contentDescription = expandCd }
                ) {
                    Icon(
                        imageVector = if (isExpanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(22.dp)
                    )
                }
            }

            AnimatedVisibility(
                visible = isExpanded,
                enter = expandVertically(spring(stiffness = Spring.StiffnessMediumLow)) + fadeIn(),
                exit = shrinkVertically(spring(stiffness = Spring.StiffnessMediumLow)) + fadeOut()
            ) {
                Column {
                    HorizontalDivider(color = semantic.subtleDivider)

                    // Show detected entries first; if none detected (or in batch mode), show all category fields
                    // so the user can still uncheck fields for other photos in the batch!
                    val specsToShow = if (detectedEntries.isNotEmpty() && !isBatchMode) {
                        detectedEntries.map { it.spec }
                    } else {
                        val detectedOrdered = detectedEntries.map { it.spec }
                        val remaining = categorySpecs.filter { it.id !in detectedMap }
                        detectedOrdered + remaining
                    }

                    specsToShow.forEachIndexed { idx, spec ->
                        val entry: ExtractedMetadataEntry? = detectedMap[spec.id]
                        val isKept = spec.id in keptFieldIds
                        MetadataFieldRow(
                            label = spec.labelDe,
                            value = entry?.displayValue ?: stringResource(R.string.category_empty_hint),
                            isPresentInCurrentPhoto = entry != null,
                            isKept = isKept,
                            onToggle = { onToggleField(spec.id) },
                            testTag = "field_row_${spec.id}"
                        )
                        if (idx < specsToShow.lastIndex) {
                            HorizontalDivider(
                                modifier = Modifier.padding(horizontal = 16.dp),
                                color = semantic.subtleDivider.copy(alpha = 0.6f)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MetadataFieldRow(
    label: String,
    value: String,
    isPresentInCurrentPhoto: Boolean,
    isKept: Boolean,
    onToggle: () -> Unit,
    testTag: String
) {
    val semantic = LocalExifSemanticColors.current
    val tagCd = stringResource(R.string.tag_checkbox_cd, label)

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onToggle)
            .padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp)
            .testTag(testTag),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.bodyMedium.copy(
                        fontWeight = if (isPresentInCurrentPhoto) FontWeight.Medium else FontWeight.Normal
                    ),
                    color = MaterialTheme.colorScheme.onSurface.copy(
                        alpha = when {
                            !isKept -> 0.55f
                            isPresentInCurrentPhoto -> 1f
                            else -> 0.65f
                        }
                    ),
                    textDecoration = if (!isKept) TextDecoration.LineThrough else TextDecoration.None
                )
            }
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = value,
                style = if (isPresentInCurrentPhoto) MonoValueStyle else MaterialTheme.typography.bodySmall,
                color = when {
                    !isKept && isPresentInCurrentPhoto -> semantic.removeAccent
                    isPresentInCurrentPhoto -> MaterialTheme.colorScheme.onSurfaceVariant
                    else -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f)
                },
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                textDecoration = if (!isKept && isPresentInCurrentPhoto) TextDecoration.LineThrough else TextDecoration.None
            )
        }

        Spacer(modifier = Modifier.width(8.dp))

        Checkbox(
            checked = isKept,
            onCheckedChange = { onToggle() },
            modifier = Modifier.semantics { contentDescription = tagCd },
            colors = CheckboxDefaults.colors(
                checkedColor = semantic.keepAccent,
                uncheckedColor = semantic.removeAccent,
                checkmarkColor = Color.White
            )
        )
    }
}

@Composable
fun StatusPill(
    label: String,
    containerColor: Color,
    contentColor: Color,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(999.dp),
        color = containerColor
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = contentColor,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.5.dp)
        )
    }
}

@Composable
fun categoryTitle(category: MetadataCategory): String = when (category) {
    MetadataCategory.AI_FLAG -> stringResource(R.string.ai_flag_title)
    MetadataCategory.LOCATION -> stringResource(R.string.cat_location)
    MetadataCategory.DATE_TIME -> stringResource(R.string.cat_date)
    MetadataCategory.CAMERA -> stringResource(R.string.cat_camera)
    MetadataCategory.EXPOSURE -> stringResource(R.string.cat_exposure)
    MetadataCategory.AUTHOR_SOFTWARE -> stringResource(R.string.cat_author)
    MetadataCategory.IMAGE_TECH -> stringResource(R.string.cat_image)
}

fun categoryIcon(category: MetadataCategory): ImageVector = when (category) {
    MetadataCategory.AI_FLAG -> Icons.Rounded.AutoAwesome
    MetadataCategory.LOCATION -> Icons.Rounded.LocationOn
    MetadataCategory.DATE_TIME -> Icons.Rounded.CalendarMonth
    MetadataCategory.CAMERA -> Icons.Rounded.PhotoCamera
    MetadataCategory.EXPOSURE -> Icons.Rounded.Tune
    MetadataCategory.AUTHOR_SOFTWARE -> Icons.Rounded.EditNote
    MetadataCategory.IMAGE_TECH -> Icons.Rounded.AspectRatio
}

fun formatFileSize(bytes: Long): String {
    if (bytes <= 0) return "—"
    val kb = bytes / 1024.0
    val mb = kb / 1024.0
    return when {
        mb >= 1.0 -> String.format(java.util.Locale.GERMAN, "%.2f MB", mb)
        kb >= 1.0 -> String.format(java.util.Locale.GERMAN, "%.0f KB", kb)
        else -> "$bytes B"
    }
}
