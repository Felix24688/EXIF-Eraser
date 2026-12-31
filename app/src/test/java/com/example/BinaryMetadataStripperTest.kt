package com.example

import com.example.data.BinaryMetadataStripper
import com.example.model.MetadataCatalog
import com.example.model.MetadataCategory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.nio.charset.StandardCharsets

class BinaryMetadataStripperTest {

    @Test
    fun defaultSelection_removesOnlyAiFlag_keepsAllOtherMetadata() {
        val defaultKept = MetadataCatalog.defaultKeptFieldIds()

        // All AI-Flag fields must be unchecked (removed) by default
        MetadataCatalog.aiFieldIds.forEach { aiId ->
            assertFalse("AI field $aiId should be unchecked by default", aiId in defaultKept)
        }

        // All non-AI fields (GPS, Date, Camera, Exposure, Author, Image) must be checked (kept) by default
        MetadataCatalog.allSpecs
            .filter { it.category != MetadataCategory.AI_FLAG }
            .forEach { spec ->
                assertTrue("Standard field ${spec.id} should be checked by default", spec.id in defaultKept)
            }
    }

    @Test
    fun categorySortOrder_placesAiFlagAtVeryTop_followedByMostRelevant() {
        val ordered = MetadataCategory.entries.sortedBy { it.sortOrder }
        assertEquals(MetadataCategory.AI_FLAG, ordered[0])
        assertEquals(MetadataCategory.LOCATION, ordered[1])
        assertEquals(MetadataCategory.DATE_TIME, ordered[2])
        assertEquals(MetadataCategory.CAMERA, ordered[3])
    }

    @Test
    fun outputFileName_appendsExifWbSuffixToOriginalStem() {
        assertEquals(
            "Urlaub_2026_EXIF-WB.jpg",
            com.example.data.ExifMetadataRepository.buildOutputFileName("Urlaub_2026.jpg", "jpg")
        )
        assertEquals(
            "Strand Foto_EXIF-WB.png",
            com.example.data.ExifMetadataRepository.buildOutputFileName("Strand Foto.png", "png")
        )
        assertEquals(
            "IMG_0042_EXIF-WB.jpg",
            com.example.data.ExifMetadataRepository.buildOutputFileName("IMG_0042_EXIF-WB.jpg", "jpg")
        )
    }

    @Test
    fun exifTimestampParsing_roundTripsWithTimezoneOffset() {
        val millis = com.example.data.ExifMetadataRepository.parseExifTimestampMillis(
            exifDateTime = "2025:07:14 18:45:10",
            offsetTime = "+02:00"
        )
        assertNotNull(millis)
        val formatted = com.example.data.ExifMetadataRepository.formatExifDateTime(
            epochMillis = millis!!,
            timeZone = java.util.TimeZone.getTimeZone("GMT+02:00")
        )
        assertEquals("2025:07:14 18:45:10", formatted)
    }

    @Test
    fun jpegAiFlagInspectionAndLosslessStripping_removesIptcAndC2paWhilePreservingPixels() {
        val sampleXmp = """
            <x:xmpmeta xmlns:x="adobe:ns:meta/">
              <rdf:RDF xmlns:rdf="http://www.w3.org/1999/02/22-rdf-syntax-ns#">
                <rdf:Description
                  xmlns:iptcExt="http://iptc.org/std/Iptc4xmpExt/2008-02-29/"
                  xmlns:photoshop="http://ns.adobe.com/photoshop/1.0/"
                  iptcExt:DigitalSourceType="http://cv.iptc.org/newscodes/digitalsourcetype/trainedAlgorithmicMedia"
                  photoshop:Credit="Made with Google AI"
                  dc:title="Sunset"/>
              </rdf:RDF>
            </x:xmpmeta>
        """.trimIndent()

        val fakePixelScanData = byteArrayOf(0xFF.toByte(), 0xDA.toByte(), 0x00, 0x08, 0x11, 0x22, 0x33, 0x44, 0xFF.toByte(), 0xD9.toByte())
        val jpegBytes = buildSyntheticJpeg(xmpXml = sampleXmp, includeC2paApp11 = true, scanData = fakePixelScanData)

        // Inspect before stripping
        val before = BinaryMetadataStripper.inspectBytes(jpegBytes)
        assertTrue(before.hasAnyAiFlag)
        assertNotNull(before.iptcDigitalSourceValue)
        assertTrue(before.hasC2paSegment)
        assertEquals("Made with Google AI", before.generatorMarkerValue)

        // Strip AI flags
        val stripped = BinaryMetadataStripper.stripAiMetadataFromBytes(
            bytes = jpegBytes,
            removeIptc = true,
            removeC2pa = true,
            removeGeneratorMarkers = true
        )

        // Verify AI flags are completely gone
        val after = BinaryMetadataStripper.inspectBytes(stripped)
        assertFalse(after.hasAnyAiFlag)
        assertNull(after.iptcDigitalSourceValue)
        assertFalse(after.hasC2paSegment)
        assertNull(after.generatorMarkerValue)

        // Verify pixel entropy scan data remained byte-for-byte intact
        val strippedStr = String(stripped, StandardCharsets.ISO_8859_1)
        assertTrue(strippedStr.contains("dc:title=\"Sunset\""))
        assertTrue(stripped.copyOfRange(stripped.size - fakePixelScanData.size, stripped.size).contentEquals(fakePixelScanData))
    }

    private fun buildSyntheticJpeg(
        xmpXml: String,
        includeC2paApp11: Boolean,
        scanData: ByteArray
    ): ByteArray {
        val out = ByteArrayOutputStream()
        // SOI
        out.write(0xFF)
        out.write(0xD8)

        // APP1 XMP segment
        val xmpHeader = "http://ns.adobe.com/xap/1.0/\u0000".toByteArray(StandardCharsets.US_ASCII)
        val xmpPayload = xmpHeader + xmpXml.toByteArray(StandardCharsets.UTF_8)
        val xmpSegLen = xmpPayload.size + 2
        out.write(0xFF)
        out.write(0xE1)
        out.write((xmpSegLen shr 8) and 0xFF)
        out.write(xmpSegLen and 0xFF)
        out.write(xmpPayload)

        // APP11 C2PA JUMBF segment
        if (includeC2paApp11) {
            val c2paPayload = "JP\u0000\u0000jumbc2pa.manifest.payload".toByteArray(StandardCharsets.ISO_8859_1)
            val c2paLen = c2paPayload.size + 2
            out.write(0xFF)
            out.write(0xEB)
            out.write((c2paLen shr 8) and 0xFF)
            out.write(c2paLen and 0xFF)
            out.write(c2paPayload)
        }

        // SOS + EOI
        out.write(scanData)
        return out.toByteArray()
    }
}
