package com.example.data

import java.io.ByteArrayOutputStream
import java.nio.charset.StandardCharsets
import java.util.zip.CRC32

/**
 * Inspects and surgically strips AI/XMP/C2PA binary metadata segments in JPEG, PNG, and WebP
 * files without degrading image pixels or accidentally wiping other user-kept EXIF tags.
 */
object BinaryMetadataStripper {

    private val XMP_HEADER = "http://ns.adobe.com/xap/1.0/\u0000".toByteArray(StandardCharsets.US_ASCII)
    private val XMP_EXT_HEADER = "http://ns.adobe.com/xmp/extension/\u0000".toByteArray(StandardCharsets.US_ASCII)
    private val PNG_SIGNATURE = byteArrayOf(
        0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A
    )

    private val AI_DIGITAL_SOURCE_PATTERNS = listOf(
        "trainedalgorithmicmedia",
        "compositewithtrainedalgorithmicmedia",
        "algorithmicmedia",
        "compositesynthetic",
        "trainedalgorithmicdata",
        "algorithmicallyenhanced"
    )

    private val AI_GENERATOR_KEYWORDS = listOf(
        "made with google ai",
        "edited with google ai",
        "google ai",
        "galaxy ai",
        "adobe firefly",
        "firefly",
        "midjourney",
        "dall-e",
        "dall·e",
        "openai",
        "stable diffusion",
        "comfyui",
        "automatic1111",
        "generative fill",
        "generative expand",
        "magic editor",
        "reimagine",
        "ai generated",
        "ai-generated",
        "ki-generiert",
        "synthetic media",
        "c2pa"
    )

    data class AiInspectionResult(
        val iptcDigitalSourceValue: String? = null,
        val hasC2paSegment: Boolean = false,
        val c2paSummary: String? = null,
        val generatorMarkerValue: String? = null,
        val rawXmpPresent: Boolean = false
    ) {
        val hasAnyAiFlag: Boolean
            get() = iptcDigitalSourceValue != null || hasC2paSegment || generatorMarkerValue != null
    }

    fun inspectBytes(
        bytes: ByteArray,
        exifXmp: String? = null,
        exifSoftware: String? = null,
        exifUserComment: String? = null,
        exifDescription: String? = null
    ): AiInspectionResult {
        var xmpPayloads = mutableListOf<String>()
        if (!exifXmp.isNullOrBlank()) {
            xmpPayloads.add(exifXmp)
        }
        var hasC2pa = false
        var c2paLabel: String? = null
        val pngTextHints = mutableListOf<String>()

        when {
            isJpeg(bytes) -> {
                val scan = scanJpegSegments(bytes)
                xmpPayloads.addAll(scan.xmpStrings)
                hasC2pa = scan.hasC2paApp11
                if (hasC2pa) {
                    c2paLabel = "JUMBF / C2PA Content Credentials (APP11)"
                }
            }
            isPng(bytes) -> {
                val scan = scanPngChunks(bytes)
                xmpPayloads.addAll(scan.xmpStrings)
                pngTextHints.addAll(scan.textEntries)
                if (scan.hasC2pa) {
                    hasC2pa = true
                    c2paLabel = "C2PA Content Credentials (PNG)"
                }
            }
            isWebP(bytes) -> {
                val xmp = extractWebPXmp(bytes)
                if (!xmp.isNullOrBlank()) xmpPayloads.add(xmp)
            }
        }

        val combinedXmp = xmpPayloads.joinToString("\n")
        val rawXmpPresent = combinedXmp.isNotBlank()

        val iptcValue = extractIptcDigitalSourceType(combinedXmp)

        if (!hasC2pa && combinedXmp.contains("c2pa", ignoreCase = true)) {
            hasC2pa = true
            c2paLabel = "C2PA Manifest-Referenz (XMP)"
        }

        val generatorCandidates = buildList {
            extractXmpCreditOrCreator(combinedXmp)?.let { add(it) }
            if (!exifSoftware.isNullOrBlank() && containsAiKeyword(exifSoftware)) {
                add("Software: ${exifSoftware.trim()}")
            }
            if (!exifUserComment.isNullOrBlank() && containsAiKeyword(exifUserComment)) {
                add("Kommentar: ${exifUserComment.trim().take(80)}")
            }
            if (!exifDescription.isNullOrBlank() && containsAiKeyword(exifDescription)) {
                add("Beschreibung: ${exifDescription.trim().take(80)}")
            }
            pngTextHints.filter { containsAiKeyword(it) || it.startsWith("parameters:", true) || it.startsWith("prompt:", true) }
                .forEach { add(it.take(90)) }
        }

        return AiInspectionResult(
            iptcDigitalSourceValue = iptcValue,
            hasC2paSegment = hasC2pa,
            c2paSummary = c2paLabel,
            generatorMarkerValue = generatorCandidates.distinct().firstOrNull(),
            rawXmpPresent = rawXmpPresent
        )
    }

    fun containsAiKeyword(value: String?): Boolean {
        if (value.isNullOrBlank()) return false
        val lower = value.lowercase()
        return AI_GENERATOR_KEYWORDS.any { lower.contains(it) } ||
            AI_DIGITAL_SOURCE_PATTERNS.any { lower.contains(it) }
    }

    /**
     * Surgically strips AI flags (IPTC DigitalSourceType, C2PA APP11 JUMBF, AI XMP/PNG text markers)
     * from image bytes while leaving pixel data lossless and EXIF APP1 intact for ExifInterface.
     */
    fun stripAiMetadataFromBytes(
        bytes: ByteArray,
        removeIptc: Boolean,
        removeC2pa: Boolean,
        removeGeneratorMarkers: Boolean
    ): ByteArray {
        if (!removeIptc && !removeC2pa && !removeGeneratorMarkers) return bytes
        return when {
            isJpeg(bytes) -> stripJpegAiSegments(bytes, removeIptc, removeC2pa, removeGeneratorMarkers)
            isPng(bytes) -> stripPngAiChunks(bytes, removeIptc, removeC2pa, removeGeneratorMarkers)
            isWebP(bytes) -> stripWebPXmp(bytes, removeIptc, removeC2pa, removeGeneratorMarkers)
            else -> bytes
        }
    }

    internal fun sanitizeXmpXml(
        xmp: String,
        removeIptc: Boolean,
        removeC2pa: Boolean,
        removeGeneratorMarkers: Boolean
    ): String {
        var result = xmp

        if (removeIptc) {
            // Remove attribute form: iptcExt:DigitalSourceType="..." or Iptc4xmpExt:DigitalSourceType="..."
            result = result.replace(
                Regex("""\s+[A-Za-z0-9_]+:DigitalSourceType\s*=\s*"[^"]*""""),
                ""
            )
            // Remove element form: <iptcExt:DigitalSourceType>...</iptcExt:DigitalSourceType>
            result = result.replace(
                Regex("""<[A-Za-z0-9_]+:DigitalSourceType\b[^>]*>.*?</[A-Za-z0-9_]+:DigitalSourceType>""", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE)),
                ""
            )
            // Remove rdf:resource form
            result = result.replace(
                Regex("""<[A-Za-z0-9_]+:DigitalSourceType\b[^>]*/\s*>""", RegexOption.IGNORE_CASE),
                ""
            )
        }

        if (removeC2pa) {
            result = result.replace(
                Regex("""<[A-Za-z0-9_]*c2pa[A-Za-z0-9_:]*\b[^>]*>.*?</[A-Za-z0-9_]*c2pa[A-Za-z0-9_:]*>""", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE)),
                ""
            )
            result = result.replace(
                Regex("""\s+[A-Za-z0-9_]*c2pa[A-Za-z0-9_:]*\s*=\s*"[^"]*"""", RegexOption.IGNORE_CASE),
                ""
            )
        }

        if (removeGeneratorMarkers) {
            // Strip credit/CreatorTool/softwareAgent attributes only when they contain AI keywords
            result = stripMatchingXmlAttr(result, "credit")
            result = stripMatchingXmlAttr(result, "CreatorTool")
            result = stripMatchingXmlAttr(result, "softwareAgent")
            result = stripMatchingXmlElement(result, "credit")
            result = stripMatchingXmlElement(result, "CreatorTool")
            result = stripMatchingXmlElement(result, "softwareAgent")
        }

        return result
    }

    private fun stripMatchingXmlAttr(xml: String, localName: String): String {
        val regex = Regex("""\s+[A-Za-z0-9_]+:$localName\s*=\s*"([^"]*)"""", RegexOption.IGNORE_CASE)
        return regex.replace(xml) { match ->
            val attrVal = match.groupValues[1]
            if (containsAiKeyword(attrVal)) "" else match.value
        }
    }

    private fun stripMatchingXmlElement(xml: String, localName: String): String {
        val regex = Regex(
            """<([A-Za-z0-9_]+:$localName)\b[^>]*>(.*?)</\1>""",
            setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE)
        )
        return regex.replace(xml) { match ->
            val inner = match.groupValues[2]
            if (containsAiKeyword(inner)) "" else match.value
        }
    }

    private fun extractIptcDigitalSourceType(xmp: String): String? {
        if (xmp.isBlank()) return null
        val attrMatch = Regex(
            """[A-Za-z0-9_]+:DigitalSourceType\s*=\s*"([^"]+)"""",
            RegexOption.IGNORE_CASE
        ).find(xmp)
        val elemMatch = Regex(
            """<[A-Za-z0-9_]+:DigitalSourceType\b[^>]*>([^<]+)</[A-Za-z0-9_]+:DigitalSourceType>""",
            RegexOption.IGNORE_CASE
        ).find(xmp)
        val resourceMatch = Regex(
            """<[A-Za-z0-9_]+:DigitalSourceType\b[^>]*rdf:resource\s*=\s*"([^"]+)"""",
            RegexOption.IGNORE_CASE
        ).find(xmp)

        val raw = attrMatch?.groupValues?.get(1)
            ?: elemMatch?.groupValues?.get(1)
            ?: resourceMatch?.groupValues?.get(1)
            ?: return null

        val lower = raw.lowercase()
        val isAiSource = AI_DIGITAL_SOURCE_PATTERNS.any { lower.contains(it) }
        if (!isAiSource) return null

        val slug = raw.substringAfterLast('/').trim()
        return when {
            slug.equals("trainedAlgorithmicMedia", true) -> "KI-generiert (trainedAlgorithmicMedia)"
            slug.equals("compositeWithTrainedAlgorithmicMedia", true) -> "Mit KI bearbeitet (compositeWithTrainedAlgorithmicMedia)"
            slug.equals("algorithmicMedia", true) -> "Algorithmisch erzeugt (algorithmicMedia)"
            slug.equals("compositeSynthetic", true) -> "Synthetische Montage (compositeSynthetic)"
            else -> slug
        }
    }

    private fun extractXmpCreditOrCreator(xmp: String): String? {
        if (xmp.isBlank()) return null
        val candidates = listOf("credit", "CreatorTool", "softwareAgent")
        for (name in candidates) {
            val attrRegex = Regex("""[A-Za-z0-9_]+:$name\s*=\s*"([^"]+)"""", RegexOption.IGNORE_CASE)
            attrRegex.findAll(xmp).forEach { m ->
                val v = m.groupValues[1].trim()
                if (containsAiKeyword(v)) return v
            }
            val elemRegex = Regex(
                """<[A-Za-z0-9_]+:$name\b[^>]*>([^<]+)</[A-Za-z0-9_]+:$name>""",
                RegexOption.IGNORE_CASE
            )
            elemRegex.findAll(xmp).forEach { m ->
                val v = m.groupValues[1].trim()
                if (containsAiKeyword(v)) return v
            }
        }
        return null
    }

    // ---- JPEG parsing & lossless segment rewriting ----

    private data class JpegScan(
        val xmpStrings: List<String>,
        val hasC2paApp11: Boolean
    )

    fun isJpeg(bytes: ByteArray): Boolean =
        bytes.size >= 4 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xD8.toByte()

    private fun scanJpegSegments(bytes: ByteArray): JpegScan {
        val xmpList = mutableListOf<String>()
        var hasC2pa = false
        var pos = 2
        while (pos + 3 < bytes.size) {
            if (bytes[pos] != 0xFF.toByte()) break
            while (pos < bytes.size && bytes[pos] == 0xFF.toByte()) pos++
            if (pos >= bytes.size) break
            val marker = bytes[pos].toInt() and 0xFF
            pos++
            if (marker == 0xDA || marker == 0xD9) break // SOS or EOI
            if (marker in 0xD0..0xD7 || marker == 0x01) continue // Standalone markers
            if (pos + 1 >= bytes.size) break
            val segLen = ((bytes[pos].toInt() and 0xFF) shl 8) or (bytes[pos + 1].toInt() and 0xFF)
            if (segLen < 2 || pos + segLen > bytes.size) break

            val payloadStart = pos + 2
            val payloadLen = segLen - 2

            if (marker == 0xE1 && payloadLen > XMP_HEADER.size &&
                startsWithBytes(bytes, payloadStart, XMP_HEADER)
            ) {
                val xmpStr = String(
                    bytes,
                    payloadStart + XMP_HEADER.size,
                    payloadLen - XMP_HEADER.size,
                    StandardCharsets.UTF_8
                )
                xmpList.add(xmpStr)
            } else if (marker == 0xEB) { // APP11 - JUMBF / C2PA
                val previewLen = minOf(payloadLen, 256)
                val snippet = String(bytes, payloadStart, previewLen, StandardCharsets.ISO_8859_1)
                if (snippet.contains("c2pa", ignoreCase = true) ||
                    snippet.contains("jumb", ignoreCase = true)
                ) {
                    hasC2pa = true
                }
            }
            pos += segLen
        }
        return JpegScan(xmpList, hasC2pa)
    }

    private fun stripJpegAiSegments(
        bytes: ByteArray,
        removeIptc: Boolean,
        removeC2pa: Boolean,
        removeGeneratorMarkers: Boolean
    ): ByteArray {
        val out = ByteArrayOutputStream(bytes.size)
        out.write(0xFF)
        out.write(0xD8)

        var pos = 2
        while (pos < bytes.size) {
            if (bytes[pos] != 0xFF.toByte()) {
                out.write(bytes, pos, bytes.size - pos)
                break
            }
            val markerStart = pos
            while (pos < bytes.size && bytes[pos] == 0xFF.toByte()) pos++
            if (pos >= bytes.size) {
                out.write(bytes, markerStart, bytes.size - markerStart)
                break
            }
            val marker = bytes[pos].toInt() and 0xFF
            pos++

            // SOS (0xDA) or EOI (0xD9): copy the entire rest of the image untouched!
            if (marker == 0xDA || marker == 0xD9) {
                out.write(bytes, markerStart, bytes.size - markerStart)
                break
            }

            if (marker in 0xD0..0xD7 || marker == 0x01) {
                out.write(bytes, markerStart, pos - markerStart)
                continue
            }

            if (pos + 1 >= bytes.size) {
                out.write(bytes, markerStart, bytes.size - markerStart)
                break
            }

            val segLen = ((bytes[pos].toInt() and 0xFF) shl 8) or (bytes[pos + 1].toInt() and 0xFF)
            if (segLen < 2 || pos + segLen > bytes.size) {
                out.write(bytes, markerStart, bytes.size - markerStart)
                break
            }

            val payloadStart = pos + 2
            val payloadLen = segLen - 2

            if (marker == 0xEB && removeC2pa) {
                // Drop APP11 JUMBF / C2PA segment
                val previewLen = minOf(payloadLen, 256)
                val snippet = String(bytes, payloadStart, previewLen, StandardCharsets.ISO_8859_1)
                if (snippet.contains("c2pa", ignoreCase = true) ||
                    snippet.contains("jumb", ignoreCase = true)
                ) {
                    pos += segLen
                    continue
                }
            }

            if (marker == 0xE1 && payloadLen > XMP_EXT_HEADER.size &&
                startsWithBytes(bytes, payloadStart, XMP_EXT_HEADER) &&
                (removeIptc || removeC2pa || removeGeneratorMarkers)
            ) {
                // Drop Extended XMP if it contains AI/C2PA data
                val extText = String(bytes, payloadStart, minOf(payloadLen, 4096), StandardCharsets.ISO_8859_1)
                if (containsAiKeyword(extText) || extText.contains("DigitalSourceType", true)) {
                    pos += segLen
                    continue
                }
            }

            if (marker == 0xE1 && payloadLen > XMP_HEADER.size &&
                startsWithBytes(bytes, payloadStart, XMP_HEADER)
            ) {
                val originalXmp = String(
                    bytes,
                    payloadStart + XMP_HEADER.size,
                    payloadLen - XMP_HEADER.size,
                    StandardCharsets.UTF_8
                )
                val sanitized = sanitizeXmpXml(originalXmp, removeIptc, removeC2pa, removeGeneratorMarkers)
                val sanitizedBytes = sanitized.toByteArray(StandardCharsets.UTF_8)
                val newPayloadLen = XMP_HEADER.size + sanitizedBytes.size
                if (newPayloadLen + 2 <= 65535) {
                    out.write(0xFF)
                    out.write(0xE1)
                    val newSegLen = newPayloadLen + 2
                    out.write((newSegLen shr 8) and 0xFF)
                    out.write(newSegLen and 0xFF)
                    out.write(XMP_HEADER)
                    out.write(sanitizedBytes)
                }
                pos += segLen
                continue
            }

            // Copy segment verbatim
            out.write(bytes, markerStart, (pos - markerStart) + segLen)
            pos += segLen
        }

        return out.toByteArray()
    }

    // ---- PNG parsing & lossless chunk rewriting ----

    private data class PngScan(
        val xmpStrings: List<String>,
        val textEntries: List<String>,
        val hasC2pa: Boolean
    )

    fun isPng(bytes: ByteArray): Boolean =
        bytes.size >= PNG_SIGNATURE.size && startsWithBytes(bytes, 0, PNG_SIGNATURE)

    private fun scanPngChunks(bytes: ByteArray): PngScan {
        val xmpList = mutableListOf<String>()
        val texts = mutableListOf<String>()
        var hasC2pa = false
        var pos = 8
        while (pos + 12 <= bytes.size) {
            val length = readInt32BE(bytes, pos)
            if (length < 0 || pos + 12 + length > bytes.size) break
            val type = String(bytes, pos + 4, 4, StandardCharsets.US_ASCII)
            val dataStart = pos + 8

            if (type == "caBX" || type == "c2pa") {
                hasC2pa = true
            } else if (type == "iTXt" || type == "tEXt") {
                val raw = String(bytes, dataStart, length, StandardCharsets.UTF_8)
                val nullIdx = raw.indexOf('\u0000')
                if (nullIdx > 0) {
                    val key = raw.substring(0, nullIdx)
                    val value = raw.substring(nullIdx + 1).replace("\u0000", "").trim()
                    if (key.equals("XML:com.adobe.xmp", true)) {
                        xmpList.add(value)
                    } else if (value.isNotEmpty()) {
                        texts.add("$key: $value")
                    }
                }
            }
            pos += 12 + length
            if (type == "IEND") break
        }
        return PngScan(xmpList, texts, hasC2pa)
    }

    private fun stripPngAiChunks(
        bytes: ByteArray,
        removeIptc: Boolean,
        removeC2pa: Boolean,
        removeGeneratorMarkers: Boolean
    ): ByteArray {
        val out = ByteArrayOutputStream(bytes.size)
        out.write(PNG_SIGNATURE)
        var pos = 8
        while (pos + 12 <= bytes.size) {
            val length = readInt32BE(bytes, pos)
            if (length < 0 || pos + 12 + length > bytes.size) {
                out.write(bytes, pos, bytes.size - pos)
                break
            }
            val type = String(bytes, pos + 4, 4, StandardCharsets.US_ASCII)
            val dataStart = pos + 8
            val chunkTotal = 12 + length

            if ((type == "caBX" || type == "c2pa") && removeC2pa) {
                pos += chunkTotal
                continue
            }

            if (type == "tEXt" || type == "iTXt") {
                val raw = String(bytes, dataStart, length, StandardCharsets.UTF_8)
                val nullIdx = raw.indexOf('\u0000')
                val key = if (nullIdx > 0) raw.substring(0, nullIdx) else ""
                if (key.equals("XML:com.adobe.xmp", true)) {
                    val xmlStart = raw.indexOf('<')
                    if (xmlStart >= 0) {
                        val prefix = bytes.copyOfRange(dataStart, dataStart + xmlStart)
                        val xmp = String(bytes, dataStart + xmlStart, length - xmlStart, StandardCharsets.UTF_8)
                        val sanitized = sanitizeXmpXml(xmp, removeIptc, removeC2pa, removeGeneratorMarkers)
                        val newData = prefix + sanitized.toByteArray(StandardCharsets.UTF_8)
                        writePngChunk(out, type, newData)
                        pos += chunkTotal
                        continue
                    }
                } else if (removeGeneratorMarkers && (
                        key.equals("parameters", true) ||
                            key.equals("prompt", true) ||
                            key.equals("workflow", true) ||
                            containsAiKeyword(raw)
                        )
                ) {
                    pos += chunkTotal
                    continue
                }
            }

            out.write(bytes, pos, chunkTotal)
            pos += chunkTotal
            if (type == "IEND") break
        }
        return out.toByteArray()
    }

    private fun writePngChunk(out: ByteArrayOutputStream, type: String, data: ByteArray) {
        val typeBytes = type.toByteArray(StandardCharsets.US_ASCII)
        val len = data.size
        out.write((len shr 24) and 0xFF)
        out.write((len shr 16) and 0xFF)
        out.write((len shr 8) and 0xFF)
        out.write(len and 0xFF)
        out.write(typeBytes)
        out.write(data)
        val crc = CRC32().apply {
            update(typeBytes)
            update(data)
        }.value
        out.write(((crc shr 24) and 0xFF).toInt())
        out.write(((crc shr 16) and 0xFF).toInt())
        out.write(((crc shr 8) and 0xFF).toInt())
        out.write((crc and 0xFF).toInt())
    }

    // ---- WebP XMP inspection & sanitization ----

    fun isWebP(bytes: ByteArray): Boolean =
        bytes.size >= 12 &&
            String(bytes, 0, 4, StandardCharsets.US_ASCII) == "RIFF" &&
            String(bytes, 8, 4, StandardCharsets.US_ASCII) == "WEBP"

    private fun extractWebPXmp(bytes: ByteArray): String? {
        var pos = 12
        while (pos + 8 <= bytes.size) {
            val fourCc = String(bytes, pos, 4, StandardCharsets.US_ASCII)
            val chunkSize = readInt32LE(bytes, pos + 4)
            if (chunkSize < 0 || pos + 8 + chunkSize > bytes.size) break
            if (fourCc == "XMP ") {
                return String(bytes, pos + 8, chunkSize, StandardCharsets.UTF_8)
            }
            pos += 8 + chunkSize + (chunkSize and 1)
        }
        return null
    }

    private fun stripWebPXmp(
        bytes: ByteArray,
        removeIptc: Boolean,
        removeC2pa: Boolean,
        removeGeneratorMarkers: Boolean
    ): ByteArray {
        val out = ByteArrayOutputStream(bytes.size)
        out.write(bytes, 0, 12)
        var pos = 12
        var modified = false
        while (pos + 8 <= bytes.size) {
            val fourCc = String(bytes, pos, 4, StandardCharsets.US_ASCII)
            val chunkSize = readInt32LE(bytes, pos + 4)
            val padded = chunkSize + (chunkSize and 1)
            if (chunkSize < 0 || pos + 8 + chunkSize > bytes.size) {
                out.write(bytes, pos, bytes.size - pos)
                break
            }
            if (fourCc == "XMP ") {
                val original = String(bytes, pos + 8, chunkSize, StandardCharsets.UTF_8)
                val sanitized = sanitizeXmpXml(original, removeIptc, removeC2pa, removeGeneratorMarkers)
                val newBytes = sanitized.toByteArray(StandardCharsets.UTF_8)
                out.write("XMP ".toByteArray(StandardCharsets.US_ASCII))
                writeInt32LE(out, newBytes.size)
                out.write(newBytes)
                if ((newBytes.size and 1) == 1) out.write(0)
                modified = true
            } else {
                val copyLen = minOf(8 + padded, bytes.size - pos)
                out.write(bytes, pos, copyLen)
            }
            pos += 8 + padded
        }
        if (!modified) return bytes
        val result = out.toByteArray()
        val riffSize = result.size - 8
        result[4] = (riffSize and 0xFF).toByte()
        result[5] = ((riffSize shr 8) and 0xFF).toByte()
        result[6] = ((riffSize shr 16) and 0xFF).toByte()
        result[7] = ((riffSize shr 24) and 0xFF).toByte()
        return result
    }

    private fun startsWithBytes(data: ByteArray, offset: Int, prefix: ByteArray): Boolean {
        if (offset + prefix.size > data.size) return false
        for (i in prefix.indices) {
            if (data[offset + i] != prefix[i]) return false
        }
        return true
    }

    private fun readInt32BE(bytes: ByteArray, offset: Int): Int =
        ((bytes[offset].toInt() and 0xFF) shl 24) or
            ((bytes[offset + 1].toInt() and 0xFF) shl 16) or
            ((bytes[offset + 2].toInt() and 0xFF) shl 8) or
            (bytes[offset + 3].toInt() and 0xFF)

    private fun readInt32LE(bytes: ByteArray, offset: Int): Int =
        (bytes[offset].toInt() and 0xFF) or
            ((bytes[offset + 1].toInt() and 0xFF) shl 8) or
            ((bytes[offset + 2].toInt() and 0xFF) shl 16) or
            ((bytes[offset + 3].toInt() and 0xFF) shl 24)

    private fun writeInt32LE(out: ByteArrayOutputStream, value: Int) {
        out.write(value and 0xFF)
        out.write((value shr 8) and 0xFF)
        out.write((value shr 16) and 0xFF)
        out.write((value shr 24) and 0xFF)
    }
}
