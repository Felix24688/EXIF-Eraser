package com.example.data

import android.app.RecoverableSecurityException
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.provider.OpenableColumns
import androidx.core.content.FileProvider
import androidx.exifinterface.media.ExifInterface
import com.example.model.CleanedPhotoResult
import com.example.model.ExtractedMetadataEntry
import com.example.model.MetadataCatalog
import com.example.model.MetadataCategory
import com.example.model.OriginalDeleteOutcome
import com.example.model.PhotoMetadataItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayInputStream
import java.io.File
import java.io.FileOutputStream
import java.text.DecimalFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.UUID
import kotlin.math.abs
import kotlin.math.roundToInt

class ExifMetadataRepository(
    private val context: Context
) {
    private val contentResolver = context.contentResolver

    suspend fun inspectPhoto(uri: Uri): PhotoMetadataItem = withContext(Dispatchers.IO) {
        val (displayName, queriedSize) = queryFileInfo(uri)
        val mimeType = contentResolver.getType(uri) ?: inferMimeType(displayName)
        val rawBytes = contentResolver.openInputStream(uri)?.use { it.readBytes() }
            ?: throw IllegalStateException("Foto konnte nicht geöffnet werden")

        val fileSize = if (queriedSize > 0) queriedSize else rawBytes.size.toLong()
        val (width, height) = readDimensions(rawBytes)

        val exif = runCatching {
            ExifInterface(ByteArrayInputStream(rawBytes))
        }.getOrNull()

        val entries = mutableListOf<ExtractedMetadataEntry>()

        // 0. KI-Flag inspection (always first!)
        val exifXmp = exif?.getAttribute(ExifInterface.TAG_XMP)
        val exifSoftware = exif?.getAttribute(ExifInterface.TAG_SOFTWARE)
        val exifComment = exif?.getAttribute(ExifInterface.TAG_USER_COMMENT)
        val exifDescription = exif?.getAttribute(ExifInterface.TAG_IMAGE_DESCRIPTION)

        val aiResult = BinaryMetadataStripper.inspectBytes(
            bytes = rawBytes,
            exifXmp = exifXmp,
            exifSoftware = exifSoftware,
            exifUserComment = exifComment,
            exifDescription = exifDescription
        )

        aiResult.iptcDigitalSourceValue?.let { value ->
            entries.add(
                ExtractedMetadataEntry(
                    spec = MetadataCatalog.specById.getValue(MetadataCatalog.FIELD_AI_IPTC),
                    displayValue = value,
                    rawHint = "XMP / IPTC"
                )
            )
        }
        if (aiResult.hasC2paSegment) {
            entries.add(
                ExtractedMetadataEntry(
                    spec = MetadataCatalog.specById.getValue(MetadataCatalog.FIELD_AI_C2PA),
                    displayValue = aiResult.c2paSummary ?: "C2PA Content Credentials",
                    rawHint = "APP11 / JUMBF"
                )
            )
        }
        aiResult.generatorMarkerValue?.let { value ->
            entries.add(
                ExtractedMetadataEntry(
                    spec = MetadataCatalog.specById.getValue(MetadataCatalog.FIELD_AI_GENERATOR),
                    displayValue = value,
                    rawHint = "KI-Signatur"
                )
            )
        }

        if (exif != null) {
            extractStandardEntries(exif, entries)
        }

        val originalTimestampMillis = resolveOriginalTimestampMillis(uri, exif)

        PhotoMetadataItem(
            id = UUID.randomUUID().toString(),
            uri = uri,
            displayName = displayName,
            mimeType = mimeType,
            fileSizeBytes = fileSize,
            width = width,
            height = height,
            entries = entries,
            hasAiFlagDetected = aiResult.hasAnyAiFlag,
            rawXmpPresent = aiResult.rawXmpPresent,
            hasC2paSegment = aiResult.hasC2paSegment,
            originalTimestampMillis = originalTimestampMillis
        )
    }

    suspend fun cleanAndSavePhoto(
        item: PhotoMetadataItem,
        keptFieldIds: Set<String>,
        targetFolderTreeUri: Uri? = null,
        preserveOriginalTimestamp: Boolean = true
    ): CleanedPhotoResult = withContext(Dispatchers.IO) {
        val rawBytes = contentResolver.openInputStream(item.uri)?.use { it.readBytes() }
            ?: throw IllegalStateException("Quelldatei nicht lesbar")

        val removeIptc = MetadataCatalog.FIELD_AI_IPTC !in keptFieldIds
        val removeC2pa = MetadataCatalog.FIELD_AI_C2PA !in keptFieldIds
        val removeGenerator = MetadataCatalog.FIELD_AI_GENERATOR !in keptFieldIds
        val removeAnyAiFlag = removeIptc || removeC2pa || removeGenerator

        val cleanedDir = File(context.cacheDir, "cleaned").apply { mkdirs() }

        val isDirectlyEditableFormat = BinaryMetadataStripper.isJpeg(rawBytes) ||
            BinaryMetadataStripper.isPng(rawBytes) ||
            BinaryMetadataStripper.isWebP(rawBytes)

        val targetExt = when {
            isDirectlyEditableFormat && BinaryMetadataStripper.isPng(rawBytes) -> "png"
            isDirectlyEditableFormat && BinaryMetadataStripper.isWebP(rawBytes) -> "webp"
            else -> "jpg"
        }
        val outMimeType = when (targetExt) {
            "png" -> "image/png"
            "webp" -> "image/webp"
            else -> "image/jpeg"
        }

        val outputFileName = buildOutputFileName(item.displayName, targetExt)
        val outFile = File(cleanedDir, outputFileName)

        if (isDirectlyEditableFormat) {
            // Step 1: Surgically strip binary AI/XMP/C2PA segments losslessly
            val postBinaryStrip = BinaryMetadataStripper.stripAiMetadataFromBytes(
                bytes = rawBytes,
                removeIptc = removeIptc,
                removeC2pa = removeC2pa,
                removeGeneratorMarkers = removeGenerator
            )
            outFile.writeBytes(postBinaryStrip)

            // Step 2: Selectively clear unchecked EXIF attributes via ExifInterface
            runCatching {
                val exif = ExifInterface(outFile.absolutePath)
                applySelectiveExifRemoval(exif, keptFieldIds, removeGenerator)
                ensurePreservedExifTimestamp(
                    exif = exif,
                    originalTimestampMillis = item.originalTimestampMillis,
                    keptFieldIds = keptFieldIds,
                    preserveOriginalTimestamp = preserveOriginalTimestamp
                )
                exif.saveAttributes()
            }
        } else {
            // HEIC / AVIF / other formats where ExifInterface cannot save in-place:
            // Re-encode to high-quality JPEG and copy ONLY the kept EXIF tags
            val sourceExif = runCatching { ExifInterface(ByteArrayInputStream(rawBytes)) }.getOrNull()
            val bitmap = BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size)
                ?: throw IllegalStateException("Bildformat konnte nicht dekodiert werden")
            try {
                FileOutputStream(outFile).use { fos ->
                    bitmap.compress(Bitmap.CompressFormat.JPEG, 96, fos)
                }
            } finally {
                bitmap.recycle()
            }
            runCatching {
                val destExif = ExifInterface(outFile.absolutePath)
                if (sourceExif != null) {
                    copyKeptExifAttributes(sourceExif, destExif, keptFieldIds, removeGenerator)
                }
                ensurePreservedExifTimestamp(
                    exif = destExif,
                    originalTimestampMillis = item.originalTimestampMillis,
                    keptFieldIds = keptFieldIds,
                    preserveOriginalTimestamp = preserveOriginalTimestamp
                )
                destExif.saveAttributes()
            }
        }

        val timestampToApply = if (preserveOriginalTimestamp) item.originalTimestampMillis else null
        if (timestampToApply != null && timestampToApply > 0L) {
            runCatching { outFile.setLastModified(timestampToApply) }
        }

        // Save cleaned copy either to user's SAF folder or MediaStore (Pictures/EXIF Eraser)
        val savedUri = if (targetFolderTreeUri != null) {
            saveToSafFolder(
                treeUri = targetFolderTreeUri,
                file = outFile,
                displayName = outputFileName,
                mimeType = outMimeType,
                originalTimestampMillis = timestampToApply
            ) ?: throw IllegalStateException("Im ausgewählten Ordner konnte nicht gespeichert werden")
        } else {
            saveToMediaStore(
                file = outFile,
                displayName = outputFileName,
                mimeType = outMimeType,
                originalTimestampMillis = timestampToApply
            )
        }

        val shareUri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            outFile
        )

        val removedEntries = item.entries.count { it.spec.id !in keptFieldIds }
        val keptEntries = item.entries.count { it.spec.id in keptFieldIds }

        CleanedPhotoResult(
            sourceUri = item.uri,
            sourceName = outputFileName,
            outputUri = savedUri ?: shareUri,
            shareUri = shareUri,
            removedEntriesCount = removedEntries,
            keptEntriesCount = keptEntries,
            aiFlagStripped = removeAnyAiFlag && (item.hasAiFlagDetected || item.rawXmpPresent || item.hasC2paSegment),
            outputSizeBytes = outFile.length()
        )
    }

    /**
     * Deletes original source photos using zero-permission Scoped Storage APIs:
     * - MediaStore.createDeleteRequest on Android 11+ (API 30+)
     * - RecoverableSecurityException / ContentResolver.delete on Android 10 and below
     * - DocumentsContract.deleteDocument for SAF document URIs
     */
    suspend fun deleteOriginalPhotos(sourceUris: List<Uri>): OriginalDeleteOutcome =
        withContext(Dispatchers.IO) {
            if (sourceUris.isEmpty()) {
                return@withContext OriginalDeleteOutcome.Deleted(0)
            }

            val mediaStoreUris = mutableListOf<Uri>()
            val safDocumentUris = mutableListOf<Uri>()
            var readOnlyPickerCount = 0

            sourceUris.distinct().forEach { uri ->
                val resolvedMediaUri = resolveMediaStoreUri(uri)
                when {
                    resolvedMediaUri != null -> mediaStoreUris.add(resolvedMediaUri)
                    DocumentsContract.isDocumentUri(context, uri) -> safDocumentUris.add(uri)
                    else -> readOnlyPickerCount++
                }
            }

            var deletedSafCount = 0
            var failedSafCount = 0
            for (docUri in safDocumentUris) {
                val deleted = runCatching {
                    DocumentsContract.deleteDocument(contentResolver, docUri)
                }.getOrDefault(false)
                if (deleted) deletedSafCount++ else failedSafCount++
            }

            if (mediaStoreUris.isNotEmpty()) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    val intentSender = runCatching {
                        MediaStore.createDeleteRequest(contentResolver, mediaStoreUris).intentSender
                    }.getOrNull()
                    if (intentSender != null) {
                        return@withContext OriginalDeleteOutcome.NeedsSystemConfirmation(
                            intentSender = intentSender,
                            mediaStoreCount = mediaStoreUris.size,
                            alreadyDeletedSafCount = deletedSafCount,
                            skippedReadOnlyCount = readOnlyPickerCount + failedSafCount
                        )
                    }
                }

                var deletedMediaCount = 0
                for (mediaUri in mediaStoreUris) {
                    try {
                        val rows = contentResolver.delete(mediaUri, null, null)
                        if (rows > 0) deletedMediaCount++
                    } catch (secEx: SecurityException) {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q &&
                            secEx is RecoverableSecurityException
                        ) {
                            return@withContext OriginalDeleteOutcome.NeedsSystemConfirmation(
                                intentSender = secEx.userAction.actionIntent.intentSender,
                                mediaStoreCount = 1,
                                alreadyDeletedSafCount = deletedSafCount + deletedMediaCount,
                                skippedReadOnlyCount = readOnlyPickerCount + failedSafCount
                            )
                        }
                    }
                }

                val totalDeleted = deletedSafCount + deletedMediaCount
                val totalSkipped = sourceUris.size - totalDeleted
                return@withContext when {
                    totalDeleted > 0 && totalSkipped == 0 -> OriginalDeleteOutcome.Deleted(totalDeleted)
                    totalDeleted > 0 -> OriginalDeleteOutcome.PartiallyDeleted(totalDeleted, totalSkipped)
                    else -> OriginalDeleteOutcome.Failed("Original konnte vom System nicht gelöscht werden.")
                }
            }

            return@withContext when {
                deletedSafCount > 0 && readOnlyPickerCount == 0 && failedSafCount == 0 ->
                    OriginalDeleteOutcome.Deleted(deletedSafCount)
                deletedSafCount > 0 ->
                    OriginalDeleteOutcome.PartiallyDeleted(deletedSafCount, readOnlyPickerCount + failedSafCount)
                readOnlyPickerCount > 0 ->
                    OriginalDeleteOutcome.ReadOnlyPickerBlocked(readOnlyPickerCount)
                else ->
                    OriginalDeleteOutcome.Failed("Original konnte nicht gelöscht werden.")
            }
        }

    private fun resolveMediaStoreUri(uri: Uri): Uri? {
        val isPickerUri = uri.path?.contains("picker", ignoreCase = true) == true
        if (uri.authority == MediaStore.AUTHORITY && !isPickerUri) {
            return uri
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && !isPickerUri) {
            val mapped = runCatching { MediaStore.getMediaUri(context, uri) }.getOrNull()
            if (mapped != null && mapped.path?.contains("picker", ignoreCase = true) != true) {
                return mapped
            }
        }
        if (uri.authority == "com.android.providers.media.documents") {
            val docId = runCatching { DocumentsContract.getDocumentId(uri) }.getOrNull()
            val numericId = docId?.substringAfter(':')?.toLongOrNull()
            if (numericId != null) {
                return ContentUris.withAppendedId(
                    MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                    numericId
                )
            }
        }
        return null
    }

    private fun applySelectiveExifRemoval(
        exif: ExifInterface,
        keptFieldIds: Set<String>,
        removeGeneratorMarkers: Boolean
    ) {
        // Remove every standard EXIF tag whose field is NOT kept
        for (spec in MetadataCatalog.allSpecs) {
            if (spec.category == MetadataCategory.AI_FLAG) continue
            if (spec.id !in keptFieldIds) {
                for (tag in spec.exifTags) {
                    exif.setAttribute(tag, null)
                }
            }
        }

        // If AI generator marker stripping is active, clean AI strings in Software/Comment/Description
        if (removeGeneratorMarkers) {
            listOf(
                ExifInterface.TAG_SOFTWARE,
                ExifInterface.TAG_USER_COMMENT,
                ExifInterface.TAG_IMAGE_DESCRIPTION
            ).forEach { tag ->
                val value = exif.getAttribute(tag)
                if (BinaryMetadataStripper.containsAiKeyword(value)) {
                    exif.setAttribute(tag, null)
                }
            }
        }
    }

    private fun copyKeptExifAttributes(
        source: ExifInterface,
        dest: ExifInterface,
        keptFieldIds: Set<String>,
        removeGeneratorMarkers: Boolean
    ) {
        for (spec in MetadataCatalog.allSpecs) {
            if (spec.category == MetadataCategory.AI_FLAG) continue
            if (spec.id in keptFieldIds) {
                for (tag in spec.exifTags) {
                    val value = source.getAttribute(tag)
                    if (!value.isNullOrBlank()) {
                        if (removeGeneratorMarkers && BinaryMetadataStripper.containsAiKeyword(value)) {
                            continue
                        }
                        dest.setAttribute(tag, value)
                    }
                }
            }
        }
    }

    private fun ensurePreservedExifTimestamp(
        exif: ExifInterface,
        originalTimestampMillis: Long?,
        keptFieldIds: Set<String>,
        preserveOriginalTimestamp: Boolean
    ) {
        if (!preserveOriginalTimestamp || originalTimestampMillis == null || originalTimestampMillis <= 0L) {
            return
        }
        // Only write EXIF DateTimeOriginal when user did not explicitly uncheck "Aufnahmedatum"
        if (MetadataCatalog.FIELD_DATE_ORIGINAL in keptFieldIds &&
            exif.getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL).isNullOrBlank()
        ) {
            val formatted = formatExifDateTime(originalTimestampMillis)
            exif.setAttribute(ExifInterface.TAG_DATETIME_ORIGINAL, formatted)
            if (MetadataCatalog.FIELD_DATE_DIGITIZED in keptFieldIds &&
                exif.getAttribute(ExifInterface.TAG_DATETIME_DIGITIZED).isNullOrBlank()
            ) {
                exif.setAttribute(ExifInterface.TAG_DATETIME_DIGITIZED, formatted)
            }
            if (MetadataCatalog.FIELD_DATE_MODIFIED in keptFieldIds &&
                exif.getAttribute(ExifInterface.TAG_DATETIME).isNullOrBlank()
            ) {
                exif.setAttribute(ExifInterface.TAG_DATETIME, formatted)
            }
        }
    }

    private fun saveToSafFolder(
        treeUri: Uri,
        file: File,
        displayName: String,
        mimeType: String,
        originalTimestampMillis: Long?
    ): Uri? {
        return runCatching {
            val parentDocId = DocumentsContract.getTreeDocumentId(treeUri)
            val parentDocumentUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, parentDocId)
            val createdUri = DocumentsContract.createDocument(
                contentResolver,
                parentDocumentUri,
                mimeType,
                displayName
            ) ?: return null
            contentResolver.openOutputStream(createdUri)?.use { out ->
                file.inputStream().use { input -> input.copyTo(out) }
            }
            // Best-effort MediaScanner trigger for local primary storage so Camera Roll indexes EXIF DateTimeOriginal right away
            if (parentDocId.startsWith("primary:")) {
                val relDir = parentDocId.removePrefix("primary:").trim('/')
                val absPath = if (relDir.isNotEmpty()) {
                    File(Environment.getExternalStorageDirectory(), "$relDir/$displayName").absolutePath
                } else {
                    File(Environment.getExternalStorageDirectory(), displayName).absolutePath
                }
                if (originalTimestampMillis != null && originalTimestampMillis > 0L) {
                    runCatching { File(absPath).setLastModified(originalTimestampMillis) }
                }
                runCatching {
                    MediaScannerConnection.scanFile(context, arrayOf(absPath), arrayOf(mimeType), null)
                }
            }
            createdUri
        }.getOrNull()
    }

    private fun saveToMediaStore(
        file: File,
        displayName: String,
        mimeType: String,
        originalTimestampMillis: Long?
    ): Uri? {
        return runCatching {
            val validTs = originalTimestampMillis?.takeIf { it > 0L }
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, displayName)
                put(MediaStore.Images.Media.MIME_TYPE, mimeType)
                if (validTs != null) {
                    put(MediaStore.Images.Media.DATE_TAKEN, validTs)
                    put(MediaStore.Images.Media.DATE_MODIFIED, validTs / 1000L)
                    put(MediaStore.Images.Media.DATE_ADDED, validTs / 1000L)
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    put(
                        MediaStore.Images.Media.RELATIVE_PATH,
                        "${Environment.DIRECTORY_PICTURES}/EXIF Eraser"
                    )
                    put(MediaStore.Images.Media.IS_PENDING, 1)
                }
            }
            val collection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            } else {
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI
            }
            val uri = contentResolver.insert(collection, values) ?: return null
            contentResolver.openOutputStream(uri)?.use { out ->
                file.inputStream().use { input -> input.copyTo(out) }
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val doneValues = ContentValues().apply {
                    put(MediaStore.Images.Media.IS_PENDING, 0)
                    if (validTs != null) {
                        put(MediaStore.Images.Media.DATE_TAKEN, validTs)
                        put(MediaStore.Images.Media.DATE_MODIFIED, validTs / 1000L)
                    }
                }
                contentResolver.update(uri, doneValues, null, null)
            }
            uri
        }.getOrNull()
    }

    private fun resolveOriginalTimestampMillis(uri: Uri, exif: ExifInterface?): Long? {
        // 1. Highest priority: EXIF DateTimeOriginal / Digitized / DateTime
        if (exif != null) {
            val offset = exif.getAttribute(ExifInterface.TAG_OFFSET_TIME_ORIGINAL)
                ?: exif.getAttribute(ExifInterface.TAG_OFFSET_TIME)
            val fromOriginal = parseExifTimestampMillis(
                exif.getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL),
                offset
            )
            if (fromOriginal != null) return fromOriginal

            val fromDigitized = parseExifTimestampMillis(
                exif.getAttribute(ExifInterface.TAG_DATETIME_DIGITIZED),
                offset
            )
            if (fromDigitized != null) return fromDigitized

            val fromModified = parseExifTimestampMillis(
                exif.getAttribute(ExifInterface.TAG_DATETIME),
                offset
            )
            if (fromModified != null) return fromModified
        }

        // 2. Fallback: MediaStore DATE_TAKEN / DATE_MODIFIED or SAF COLUMN_LAST_MODIFIED
        return runCatching {
            contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                if (!cursor.moveToFirst()) return@use null

                val dateTakenIdx = cursor.getColumnIndex(MediaStore.MediaColumns.DATE_TAKEN)
                if (dateTakenIdx >= 0 && !cursor.isNull(dateTakenIdx)) {
                    val v = cursor.getLong(dateTakenIdx)
                    if (v > 0L) return@use v
                }

                val lastModDocIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_LAST_MODIFIED)
                if (lastModDocIdx >= 0 && !cursor.isNull(lastModDocIdx)) {
                    val v = cursor.getLong(lastModDocIdx)
                    if (v > 0L) return@use v
                }

                val dateModIdx = cursor.getColumnIndex(MediaStore.MediaColumns.DATE_MODIFIED)
                if (dateModIdx >= 0 && !cursor.isNull(dateModIdx)) {
                    val v = cursor.getLong(dateModIdx)
                    if (v > 0L) return@use if (v < 10_000_000_000L) v * 1000L else v
                }
                null
            }
        }.getOrNull()
    }

    companion object {
        const val OUTPUT_FILE_SUFFIX = "_EXIF-WB"

        fun buildOutputFileName(originalDisplayName: String, extension: String): String {
            val cleanName = originalDisplayName
                .trim()
                .replace('/', '_')
                .replace('\\', '_')
                .replace("\u0000", "")
            val stem = cleanName.substringBeforeLast('.', cleanName).ifBlank { "Foto" }
            val normalizedStem = if (stem.endsWith(OUTPUT_FILE_SUFFIX)) {
                stem
            } else {
                "$stem$OUTPUT_FILE_SUFFIX"
            }
            val cleanExt = extension.trimStart('.').ifBlank { "jpg" }
            return "$normalizedStem.$cleanExt"
        }

        fun parseExifTimestampMillis(exifDateTime: String?, offsetTime: String? = null): Long? {
            if (exifDateTime.isNullOrBlank()) return null
            val trimmed = exifDateTime.trim()
            val tz = parseOffsetTimeZone(offsetTime) ?: TimeZone.getDefault()
            val parser = SimpleDateFormat("yyyy:MM:dd HH:mm:ss", Locale.US).apply {
                isLenient = false
                timeZone = tz
            }
            return runCatching { parser.parse(trimmed)?.time }.getOrNull()
        }

        fun formatExifDateTime(epochMillis: Long, timeZone: TimeZone = TimeZone.getDefault()): String {
            val formatter = SimpleDateFormat("yyyy:MM:dd HH:mm:ss", Locale.US).apply {
                this.timeZone = timeZone
            }
            return formatter.format(Date(epochMillis))
        }

        private fun parseOffsetTimeZone(offsetTime: String?): TimeZone? {
            val raw = offsetTime?.trim() ?: return null
            if (raw.equals("Z", ignoreCase = true)) return TimeZone.getTimeZone("UTC")
            val match = Regex("""^([+-]\d{2}):?(\d{2})$""").matchEntire(raw) ?: return null
            return TimeZone.getTimeZone("GMT${match.groupValues[1]}:${match.groupValues[2]}")
        }
    }

    private fun extractStandardEntries(
        exif: ExifInterface,
        out: MutableList<ExtractedMetadataEntry>
    ) {
        fun addIfPresent(fieldId: String, value: String?, hint: String? = null) {
            val cleaned = value?.trim()
            if (!cleaned.isNullOrEmpty()) {
                out.add(
                    ExtractedMetadataEntry(
                        spec = MetadataCatalog.specById.getValue(fieldId),
                        displayValue = cleaned,
                        rawHint = hint
                    )
                )
            }
        }

        // 1. Aufnahmeort (GPS)
        val latLong = exif.latLong
        if (latLong != null) {
            val latDir = if (latLong[0] >= 0) "N" else "S"
            val lonDir = if (latLong[1] >= 0) "O" else "W"
            val formatted = String.format(
                Locale.GERMAN,
                "%.5f° %s, %.5f° %s",
                abs(latLong[0]),
                latDir,
                abs(latLong[1]),
                lonDir
            )
            addIfPresent(MetadataCatalog.FIELD_GPS_COORDS, formatted, "GPS Lat/Lon")
        }
        val altitude = exif.getAltitude(Double.NaN)
        if (!altitude.isNaN()) {
            addIfPresent(
                MetadataCatalog.FIELD_GPS_ALTITUDE,
                "${altitude.roundToInt()} m ü. NN",
                "GPSAltitude"
            )
        }
        val imgDir = exif.getAttributeDouble(ExifInterface.TAG_GPS_IMG_DIRECTION, Double.NaN)
        if (!imgDir.isNaN()) {
            addIfPresent(
                MetadataCatalog.FIELD_GPS_DIRECTION,
                "${imgDir.roundToInt()}° Kompass",
                "GPSImgDirection"
            )
        }
        val gpsDate = exif.getAttribute(ExifInterface.TAG_GPS_DATESTAMP)
        val gpsTime = exif.getAttribute(ExifInterface.TAG_GPS_TIMESTAMP)
        if (!gpsDate.isNullOrBlank() || !gpsTime.isNullOrBlank()) {
            addIfPresent(
                MetadataCatalog.FIELD_GPS_TIMESTAMP,
                listOfNotNull(gpsDate?.replace(':', '-'), gpsTime).joinToString(" • "),
                "UTC"
            )
        }

        // 2. Datum & Zeit
        addIfPresent(
            MetadataCatalog.FIELD_DATE_ORIGINAL,
            formatExifDate(exif.getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL)),
            "DateTimeOriginal"
        )
        addIfPresent(
            MetadataCatalog.FIELD_DATE_DIGITIZED,
            formatExifDate(exif.getAttribute(ExifInterface.TAG_DATETIME_DIGITIZED)),
            "DateTimeDigitized"
        )
        addIfPresent(
            MetadataCatalog.FIELD_DATE_MODIFIED,
            formatExifDate(exif.getAttribute(ExifInterface.TAG_DATETIME)),
            "DateTime"
        )
        val offset = exif.getAttribute(ExifInterface.TAG_OFFSET_TIME_ORIGINAL)
            ?: exif.getAttribute(ExifInterface.TAG_OFFSET_TIME)
        addIfPresent(MetadataCatalog.FIELD_DATE_OFFSET, offset, "UTC Offset")

        // 3. Kamera & Objektiv
        addIfPresent(MetadataCatalog.FIELD_CAMERA_MAKE, exif.getAttribute(ExifInterface.TAG_MAKE))
        addIfPresent(MetadataCatalog.FIELD_CAMERA_MODEL, exif.getAttribute(ExifInterface.TAG_MODEL))
        val lens = listOfNotNull(
            exif.getAttribute(ExifInterface.TAG_LENS_MAKE)?.trim()?.takeIf { it.isNotEmpty() },
            exif.getAttribute(ExifInterface.TAG_LENS_MODEL)?.trim()?.takeIf { it.isNotEmpty() }
        ).distinct().joinToString(" ")
        addIfPresent(MetadataCatalog.FIELD_CAMERA_LENS, lens.ifBlank { null })
        val serial = exif.getAttribute(ExifInterface.TAG_BODY_SERIAL_NUMBER)
            ?: exif.getAttribute(ExifInterface.TAG_LENS_SERIAL_NUMBER)
            ?: exif.getAttribute(ExifInterface.TAG_IMAGE_UNIQUE_ID)
        addIfPresent(MetadataCatalog.FIELD_CAMERA_SERIAL, serial)

        // 4. Belichtung & Aufnahme
        val fNum = exif.getAttributeDouble(ExifInterface.TAG_F_NUMBER, Double.NaN)
        if (!fNum.isNaN() && fNum > 0.0) {
            val formattedF = DecimalFormat("0.#").format(fNum)
            addIfPresent(MetadataCatalog.FIELD_EXP_APERTURE, "f/$formattedF")
        }
        val expTime = exif.getAttributeDouble(ExifInterface.TAG_EXPOSURE_TIME, Double.NaN)
        if (!expTime.isNaN() && expTime > 0.0) {
            val shutterText = if (expTime < 1.0) {
                "1/${(1.0 / expTime).roundToInt()} s"
            } else {
                "${DecimalFormat("0.##").format(expTime)} s"
            }
            addIfPresent(MetadataCatalog.FIELD_EXP_SHUTTER, shutterText)
        }
        val iso = exif.getAttribute(ExifInterface.TAG_PHOTOGRAPHIC_SENSITIVITY)
            ?: exif.getAttribute(ExifInterface.TAG_ISO_SPEED)
        addIfPresent(MetadataCatalog.FIELD_EXP_ISO, iso?.let { "ISO $it" })

        val focal = exif.getAttributeDouble(ExifInterface.TAG_FOCAL_LENGTH, Double.NaN)
        val focal35 = exif.getAttributeInt(ExifInterface.TAG_FOCAL_LENGTH_IN_35MM_FILM, 0)
        if (!focal.isNaN() && focal > 0.0) {
            val focalStr = "${DecimalFormat("0.#").format(focal)} mm" +
                if (focal35 > 0) " (${focal35} mm KB)" else ""
            addIfPresent(MetadataCatalog.FIELD_EXP_FOCAL, focalStr)
        }

        val flashVal = exif.getAttributeInt(ExifInterface.TAG_FLASH, -1)
        if (flashVal >= 0) {
            val fired = (flashVal and 1) == 1
            addIfPresent(
                MetadataCatalog.FIELD_EXP_FLASH,
                if (fired) "Blitz ausgelöst" else "Kein Blitz"
            )
        }
        val wb = exif.getAttributeInt(ExifInterface.TAG_WHITE_BALANCE, -1)
        if (wb >= 0) {
            addIfPresent(
                MetadataCatalog.FIELD_EXP_WHITE_BALANCE,
                if (wb == 0) "Automatisch" else "Manuell"
            )
        }
        val program = exif.getAttributeInt(ExifInterface.TAG_EXPOSURE_PROGRAM, -1)
        if (program in 1..8) {
            val label = when (program) {
                1 -> "Manuell"
                2 -> "Programmautomatik"
                3 -> "Zeitautomatik (A)"
                4 -> "Blendenautomatik (S)"
                5 -> "Kreativ"
                6 -> "Action / Sport"
                7 -> "Porträt"
                8 -> "Landschaft"
                else -> null
            }
            addIfPresent(MetadataCatalog.FIELD_EXP_PROGRAM, label)
        }

        // 5. Software & Autor
        addIfPresent(MetadataCatalog.FIELD_AUTHOR_SOFTWARE, exif.getAttribute(ExifInterface.TAG_SOFTWARE))
        addIfPresent(MetadataCatalog.FIELD_AUTHOR_ARTIST, exif.getAttribute(ExifInterface.TAG_ARTIST))
        addIfPresent(MetadataCatalog.FIELD_AUTHOR_COPYRIGHT, exif.getAttribute(ExifInterface.TAG_COPYRIGHT))
        addIfPresent(MetadataCatalog.FIELD_AUTHOR_DESCRIPTION, exif.getAttribute(ExifInterface.TAG_IMAGE_DESCRIPTION))
        val comment = exif.getAttribute(ExifInterface.TAG_USER_COMMENT)?.takeIf { it.isNotBlank() }
            ?: if (exif.getAttributeBytes(ExifInterface.TAG_MAKER_NOTE) != null) "Hersteller-MakerNote vorhanden" else null
        addIfPresent(MetadataCatalog.FIELD_AUTHOR_COMMENT, comment)

        // 6. Bild & Technik
        val orientation = exif.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_UNDEFINED)
        if (orientation != ExifInterface.ORIENTATION_UNDEFINED) {
            val orientLabel = when (orientation) {
                ExifInterface.ORIENTATION_NORMAL -> "Normal (0°)"
                ExifInterface.ORIENTATION_ROTATE_90 -> "90° im Uhrzeigersinn"
                ExifInterface.ORIENTATION_ROTATE_180 -> "180° gedreht"
                ExifInterface.ORIENTATION_ROTATE_270 -> "270° im Uhrzeigersinn"
                else -> "Ausrichtung #$orientation"
            }
            addIfPresent(MetadataCatalog.FIELD_IMG_ORIENTATION, orientLabel)
        }
        val colorSpace = exif.getAttributeInt(ExifInterface.TAG_COLOR_SPACE, -1)
        if (colorSpace >= 0) {
            val csLabel = when (colorSpace) {
                1 -> "sRGB"
                65535 -> "Unkalibriert (Display P3 / Wide)"
                else -> "Farbraum #$colorSpace"
            }
            addIfPresent(MetadataCatalog.FIELD_IMG_COLOR_SPACE, csLabel)
        }
        val xRes = exif.getAttributeDouble(ExifInterface.TAG_X_RESOLUTION, Double.NaN)
        if (!xRes.isNaN() && xRes > 0) {
            addIfPresent(MetadataCatalog.FIELD_IMG_RESOLUTION, "${xRes.roundToInt()} DPI")
        }
    }

    private fun formatExifDate(raw: String?): String? {
        if (raw.isNullOrBlank()) return null
        // EXIF format is typically "YYYY:MM:DD HH:MM:SS" -> "DD.MM.YYYY, HH:MM:SS"
        val parts = raw.trim().split(" ")
        val dateParts = parts.getOrNull(0)?.split(":")
        return if (dateParts != null && dateParts.size == 3) {
            val timePart = parts.getOrNull(1)
            val dateFormatted = "${dateParts[2]}.${dateParts[1]}.${dateParts[0]}"
            if (!timePart.isNullOrBlank()) "$dateFormatted, $timePart" else dateFormatted
        } else {
            raw.trim()
        }
    }

    private fun readDimensions(bytes: ByteArray): Pair<Int, Int> {
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
        return (opts.outWidth.coerceAtLeast(0)) to (opts.outHeight.coerceAtLeast(0))
    }

    private fun queryFileInfo(uri: Uri): Pair<String, Long> {
        var name = "foto_${System.currentTimeMillis() % 10000}.jpg"
        var size = -1L
        runCatching {
            contentResolver.query(
                uri,
                arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE),
                null,
                null,
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                    if (nameIdx >= 0) {
                        cursor.getString(nameIdx)?.takeIf { it.isNotBlank() }?.let { name = it }
                    }
                    if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) {
                        size = cursor.getLong(sizeIdx)
                    }
                }
            }
        }
        return name to size
    }

    private fun inferMimeType(name: String): String = when {
        name.endsWith(".png", ignoreCase = true) -> "image/png"
        name.endsWith(".webp", ignoreCase = true) -> "image/webp"
        name.endsWith(".heic", ignoreCase = true) || name.endsWith(".heif", ignoreCase = true) -> "image/heic"
        else -> "image/jpeg"
    }
}
