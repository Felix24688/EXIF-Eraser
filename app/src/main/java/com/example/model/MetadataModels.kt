package com.example.model

import android.content.IntentSender
import android.net.Uri
import androidx.exifinterface.media.ExifInterface

enum class MetadataCategory(val sortOrder: Int) {
    AI_FLAG(0),
    LOCATION(1),
    DATE_TIME(2),
    CAMERA(3),
    EXPOSURE(4),
    AUTHOR_SOFTWARE(5),
    IMAGE_TECH(6)
}

enum class MetadataPreset {
    DEFAULT_AI_ONLY,
    AI_AND_LOCATION,
    STRIP_ALL,
    KEEP_ALL
}

data class MetadataFieldSpec(
    val id: String,
    val category: MetadataCategory,
    val labelDe: String,
    val exifTags: List<String> = emptyList(),
    val defaultKeep: Boolean = true
)

data class ExtractedMetadataEntry(
    val spec: MetadataFieldSpec,
    val displayValue: String,
    val rawHint: String? = null
)

data class PhotoMetadataItem(
    val id: String,
    val uri: Uri,
    val displayName: String,
    val mimeType: String,
    val fileSizeBytes: Long,
    val width: Int,
    val height: Int,
    val entries: List<ExtractedMetadataEntry>,
    val hasAiFlagDetected: Boolean,
    val rawXmpPresent: Boolean,
    val hasC2paSegment: Boolean,
    val originalTimestampMillis: Long? = null
) {
    val aiEntries: List<ExtractedMetadataEntry>
        get() = entries.filter { it.spec.category == MetadataCategory.AI_FLAG }

    val standardEntries: List<ExtractedMetadataEntry>
        get() = entries.filter { it.spec.category != MetadataCategory.AI_FLAG }

    fun entriesFor(category: MetadataCategory): List<ExtractedMetadataEntry> =
        entries.filter { it.spec.category == category }
}

data class ProcessingProgress(
    val currentIndex: Int,
    val totalCount: Int,
    val currentFileName: String
)

data class CleanedPhotoResult(
    val sourceUri: Uri,
    val sourceName: String,
    val outputUri: Uri,
    val shareUri: Uri,
    val removedEntriesCount: Int,
    val keptEntriesCount: Int,
    val aiFlagStripped: Boolean,
    val outputSizeBytes: Long
)

data class BatchCleanSummary(
    val totalRequested: Int,
    val succeeded: List<CleanedPhotoResult>,
    val failedCount: Int,
    val totalTagsRemoved: Int,
    val totalAiFlagsRemoved: Int,
    val totalTagsKept: Int,
    val savedLocationLabel: String
)

sealed interface OriginalDeleteOutcome {
    data class Deleted(val deletedCount: Int) : OriginalDeleteOutcome
    data class PartiallyDeleted(val deletedCount: Int, val skippedCount: Int) : OriginalDeleteOutcome
    data class NeedsSystemConfirmation(
        val intentSender: IntentSender,
        val mediaStoreCount: Int,
        val alreadyDeletedSafCount: Int,
        val skippedReadOnlyCount: Int
    ) : OriginalDeleteOutcome
    data class ReadOnlyPickerBlocked(val count: Int) : OriginalDeleteOutcome
    data class Failed(val message: String) : OriginalDeleteOutcome
}

object MetadataCatalog {
    const val FIELD_AI_IPTC = "ai_iptc_digital_source"
    const val FIELD_AI_C2PA = "ai_c2pa_credentials"
    const val FIELD_AI_GENERATOR = "ai_generator_marker"

    const val FIELD_GPS_COORDS = "gps_coordinates"
    const val FIELD_GPS_ALTITUDE = "gps_altitude"
    const val FIELD_GPS_DIRECTION = "gps_direction"
    const val FIELD_GPS_TIMESTAMP = "gps_timestamp"

    const val FIELD_DATE_ORIGINAL = "date_original"
    const val FIELD_DATE_DIGITIZED = "date_digitized"
    const val FIELD_DATE_MODIFIED = "date_modified"
    const val FIELD_DATE_OFFSET = "date_offset"

    const val FIELD_CAMERA_MAKE = "camera_make"
    const val FIELD_CAMERA_MODEL = "camera_model"
    const val FIELD_CAMERA_LENS = "camera_lens"
    const val FIELD_CAMERA_SERIAL = "camera_serial"

    const val FIELD_EXP_APERTURE = "exp_aperture"
    const val FIELD_EXP_SHUTTER = "exp_shutter"
    const val FIELD_EXP_ISO = "exp_iso"
    const val FIELD_EXP_FOCAL = "exp_focal_length"
    const val FIELD_EXP_FLASH = "exp_flash"
    const val FIELD_EXP_WHITE_BALANCE = "exp_white_balance"
    const val FIELD_EXP_PROGRAM = "exp_program"

    const val FIELD_AUTHOR_SOFTWARE = "author_software"
    const val FIELD_AUTHOR_ARTIST = "author_artist"
    const val FIELD_AUTHOR_COPYRIGHT = "author_copyright"
    const val FIELD_AUTHOR_DESCRIPTION = "author_description"
    const val FIELD_AUTHOR_COMMENT = "author_comment"

    const val FIELD_IMG_ORIENTATION = "img_orientation"
    const val FIELD_IMG_COLOR_SPACE = "img_color_space"
    const val FIELD_IMG_RESOLUTION = "img_resolution"

    val allSpecs: List<MetadataFieldSpec> = listOf(
        // 0. KI-Flag (always top, defaultKeep = false -> removed by default!)
        MetadataFieldSpec(
            id = FIELD_AI_IPTC,
            category = MetadataCategory.AI_FLAG,
            labelDe = "IPTC DigitalSourceType",
            exifTags = listOf(ExifInterface.TAG_XMP),
            defaultKeep = false
        ),
        MetadataFieldSpec(
            id = FIELD_AI_C2PA,
            category = MetadataCategory.AI_FLAG,
            labelDe = "C2PA / Content Credentials",
            exifTags = emptyList(),
            defaultKeep = false
        ),
        MetadataFieldSpec(
            id = FIELD_AI_GENERATOR,
            category = MetadataCategory.AI_FLAG,
            labelDe = "KI-Bearbeitungs- / Generator-Tag",
            exifTags = emptyList(),
            defaultKeep = false
        ),

        // 1. Aufnahmeort (GPS)
        MetadataFieldSpec(
            id = FIELD_GPS_COORDS,
            category = MetadataCategory.LOCATION,
            labelDe = "GPS-Koordinaten",
            exifTags = listOf(
                ExifInterface.TAG_GPS_LATITUDE,
                ExifInterface.TAG_GPS_LATITUDE_REF,
                ExifInterface.TAG_GPS_LONGITUDE,
                ExifInterface.TAG_GPS_LONGITUDE_REF,
                ExifInterface.TAG_GPS_PROCESSING_METHOD,
                ExifInterface.TAG_GPS_AREA_INFORMATION,
                ExifInterface.TAG_GPS_MAP_DATUM,
                ExifInterface.TAG_GPS_DEST_LATITUDE,
                ExifInterface.TAG_GPS_DEST_LATITUDE_REF,
                ExifInterface.TAG_GPS_DEST_LONGITUDE,
                ExifInterface.TAG_GPS_DEST_LONGITUDE_REF
            ),
            defaultKeep = true
        ),
        MetadataFieldSpec(
            id = FIELD_GPS_ALTITUDE,
            category = MetadataCategory.LOCATION,
            labelDe = "Höhe über NN",
            exifTags = listOf(
                ExifInterface.TAG_GPS_ALTITUDE,
                ExifInterface.TAG_GPS_ALTITUDE_REF
            ),
            defaultKeep = true
        ),
        MetadataFieldSpec(
            id = FIELD_GPS_DIRECTION,
            category = MetadataCategory.LOCATION,
            labelDe = "Blickrichtung & Bewegung",
            exifTags = listOf(
                ExifInterface.TAG_GPS_IMG_DIRECTION,
                ExifInterface.TAG_GPS_IMG_DIRECTION_REF,
                ExifInterface.TAG_GPS_SPEED,
                ExifInterface.TAG_GPS_SPEED_REF,
                ExifInterface.TAG_GPS_TRACK,
                ExifInterface.TAG_GPS_TRACK_REF
            ),
            defaultKeep = true
        ),
        MetadataFieldSpec(
            id = FIELD_GPS_TIMESTAMP,
            category = MetadataCategory.LOCATION,
            labelDe = "GPS-Zeitstempel",
            exifTags = listOf(
                ExifInterface.TAG_GPS_DATESTAMP,
                ExifInterface.TAG_GPS_TIMESTAMP
            ),
            defaultKeep = true
        ),

        // 2. Datum & Zeit
        MetadataFieldSpec(
            id = FIELD_DATE_ORIGINAL,
            category = MetadataCategory.DATE_TIME,
            labelDe = "Aufnahmedatum",
            exifTags = listOf(
                ExifInterface.TAG_DATETIME_ORIGINAL,
                ExifInterface.TAG_SUBSEC_TIME_ORIGINAL
            ),
            defaultKeep = true
        ),
        MetadataFieldSpec(
            id = FIELD_DATE_DIGITIZED,
            category = MetadataCategory.DATE_TIME,
            labelDe = "Digitalisierungsdatum",
            exifTags = listOf(
                ExifInterface.TAG_DATETIME_DIGITIZED,
                ExifInterface.TAG_SUBSEC_TIME_DIGITIZED
            ),
            defaultKeep = true
        ),
        MetadataFieldSpec(
            id = FIELD_DATE_MODIFIED,
            category = MetadataCategory.DATE_TIME,
            labelDe = "Änderungsdatum",
            exifTags = listOf(
                ExifInterface.TAG_DATETIME,
                ExifInterface.TAG_SUBSEC_TIME
            ),
            defaultKeep = true
        ),
        MetadataFieldSpec(
            id = FIELD_DATE_OFFSET,
            category = MetadataCategory.DATE_TIME,
            labelDe = "Zeitzonen-Offset",
            exifTags = listOf(
                ExifInterface.TAG_OFFSET_TIME,
                ExifInterface.TAG_OFFSET_TIME_ORIGINAL,
                ExifInterface.TAG_OFFSET_TIME_DIGITIZED
            ),
            defaultKeep = true
        ),

        // 3. Kamera & Objektiv
        MetadataFieldSpec(
            id = FIELD_CAMERA_MAKE,
            category = MetadataCategory.CAMERA,
            labelDe = "Kamerahersteller",
            exifTags = listOf(ExifInterface.TAG_MAKE),
            defaultKeep = true
        ),
        MetadataFieldSpec(
            id = FIELD_CAMERA_MODEL,
            category = MetadataCategory.CAMERA,
            labelDe = "Kameramodell",
            exifTags = listOf(ExifInterface.TAG_MODEL),
            defaultKeep = true
        ),
        MetadataFieldSpec(
            id = FIELD_CAMERA_LENS,
            category = MetadataCategory.CAMERA,
            labelDe = "Objektiv",
            exifTags = listOf(
                ExifInterface.TAG_LENS_MAKE,
                ExifInterface.TAG_LENS_MODEL,
                ExifInterface.TAG_LENS_SPECIFICATION
            ),
            defaultKeep = true
        ),
        MetadataFieldSpec(
            id = FIELD_CAMERA_SERIAL,
            category = MetadataCategory.CAMERA,
            labelDe = "Seriennummer & Geräte-ID",
            exifTags = listOf(
                ExifInterface.TAG_BODY_SERIAL_NUMBER,
                ExifInterface.TAG_LENS_SERIAL_NUMBER,
                ExifInterface.TAG_IMAGE_UNIQUE_ID,
                ExifInterface.TAG_CAMERA_OWNER_NAME
            ),
            defaultKeep = true
        ),

        // 4. Belichtung & Aufnahme
        MetadataFieldSpec(
            id = FIELD_EXP_APERTURE,
            category = MetadataCategory.EXPOSURE,
            labelDe = "Blende",
            exifTags = listOf(
                ExifInterface.TAG_F_NUMBER,
                ExifInterface.TAG_APERTURE_VALUE,
                ExifInterface.TAG_MAX_APERTURE_VALUE
            ),
            defaultKeep = true
        ),
        MetadataFieldSpec(
            id = FIELD_EXP_SHUTTER,
            category = MetadataCategory.EXPOSURE,
            labelDe = "Belichtungszeit",
            exifTags = listOf(
                ExifInterface.TAG_EXPOSURE_TIME,
                ExifInterface.TAG_SHUTTER_SPEED_VALUE
            ),
            defaultKeep = true
        ),
        MetadataFieldSpec(
            id = FIELD_EXP_ISO,
            category = MetadataCategory.EXPOSURE,
            labelDe = "ISO-Empfindlichkeit",
            exifTags = listOf(
                ExifInterface.TAG_PHOTOGRAPHIC_SENSITIVITY,
                ExifInterface.TAG_ISO_SPEED
            ),
            defaultKeep = true
        ),
        MetadataFieldSpec(
            id = FIELD_EXP_FOCAL,
            category = MetadataCategory.EXPOSURE,
            labelDe = "Brennweite",
            exifTags = listOf(
                ExifInterface.TAG_FOCAL_LENGTH,
                ExifInterface.TAG_FOCAL_LENGTH_IN_35MM_FILM,
                ExifInterface.TAG_DIGITAL_ZOOM_RATIO
            ),
            defaultKeep = true
        ),
        MetadataFieldSpec(
            id = FIELD_EXP_FLASH,
            category = MetadataCategory.EXPOSURE,
            labelDe = "Blitz",
            exifTags = listOf(ExifInterface.TAG_FLASH),
            defaultKeep = true
        ),
        MetadataFieldSpec(
            id = FIELD_EXP_WHITE_BALANCE,
            category = MetadataCategory.EXPOSURE,
            labelDe = "Weißabgleich & Belichtungskorrektur",
            exifTags = listOf(
                ExifInterface.TAG_WHITE_BALANCE,
                ExifInterface.TAG_EXPOSURE_BIAS_VALUE,
                ExifInterface.TAG_METERING_MODE,
                ExifInterface.TAG_LIGHT_SOURCE
            ),
            defaultKeep = true
        ),
        MetadataFieldSpec(
            id = FIELD_EXP_PROGRAM,
            category = MetadataCategory.EXPOSURE,
            labelDe = "Aufnahmeprogramm",
            exifTags = listOf(
                ExifInterface.TAG_EXPOSURE_PROGRAM,
                ExifInterface.TAG_EXPOSURE_MODE,
                ExifInterface.TAG_SCENE_CAPTURE_TYPE
            ),
            defaultKeep = true
        ),

        // 5. Software & Autor
        MetadataFieldSpec(
            id = FIELD_AUTHOR_SOFTWARE,
            category = MetadataCategory.AUTHOR_SOFTWARE,
            labelDe = "Software / App",
            exifTags = listOf(ExifInterface.TAG_SOFTWARE),
            defaultKeep = true
        ),
        MetadataFieldSpec(
            id = FIELD_AUTHOR_ARTIST,
            category = MetadataCategory.AUTHOR_SOFTWARE,
            labelDe = "Urheber / Fotograf",
            exifTags = listOf(ExifInterface.TAG_ARTIST),
            defaultKeep = true
        ),
        MetadataFieldSpec(
            id = FIELD_AUTHOR_COPYRIGHT,
            category = MetadataCategory.AUTHOR_SOFTWARE,
            labelDe = "Copyright",
            exifTags = listOf(ExifInterface.TAG_COPYRIGHT),
            defaultKeep = true
        ),
        MetadataFieldSpec(
            id = FIELD_AUTHOR_DESCRIPTION,
            category = MetadataCategory.AUTHOR_SOFTWARE,
            labelDe = "Bildbeschreibung",
            exifTags = listOf(ExifInterface.TAG_IMAGE_DESCRIPTION),
            defaultKeep = true
        ),
        MetadataFieldSpec(
            id = FIELD_AUTHOR_COMMENT,
            category = MetadataCategory.AUTHOR_SOFTWARE,
            labelDe = "Benutzerkommentar & MakerNote",
            exifTags = listOf(
                ExifInterface.TAG_USER_COMMENT,
                ExifInterface.TAG_MAKER_NOTE
            ),
            defaultKeep = true
        ),

        // 6. Bild & Technik
        MetadataFieldSpec(
            id = FIELD_IMG_ORIENTATION,
            category = MetadataCategory.IMAGE_TECH,
            labelDe = "Ausrichtung",
            exifTags = listOf(ExifInterface.TAG_ORIENTATION),
            defaultKeep = true
        ),
        MetadataFieldSpec(
            id = FIELD_IMG_COLOR_SPACE,
            category = MetadataCategory.IMAGE_TECH,
            labelDe = "Farbraum",
            exifTags = listOf(ExifInterface.TAG_COLOR_SPACE),
            defaultKeep = true
        ),
        MetadataFieldSpec(
            id = FIELD_IMG_RESOLUTION,
            category = MetadataCategory.IMAGE_TECH,
            labelDe = "DPI / Druckauflösung",
            exifTags = listOf(
                ExifInterface.TAG_X_RESOLUTION,
                ExifInterface.TAG_Y_RESOLUTION,
                ExifInterface.TAG_RESOLUTION_UNIT
            ),
            defaultKeep = true
        )
    )

    val specById: Map<String, MetadataFieldSpec> = allSpecs.associateBy { it.id }

    val aiFieldIds: Set<String> = allSpecs
        .filter { it.category == MetadataCategory.AI_FLAG }
        .map { it.id }
        .toSet()

    val standardCategories: List<MetadataCategory> = MetadataCategory.entries
        .filter { it != MetadataCategory.AI_FLAG }
        .sortedBy { it.sortOrder }

    fun defaultKeptFieldIds(): Set<String> =
        allSpecs.filter { it.defaultKeep }.map { it.id }.toSet()

    fun fieldIdsForCategory(category: MetadataCategory): Set<String> =
        allSpecs.filter { it.category == category }.map { it.id }.toSet()
}
