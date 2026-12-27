package com.turbo.download.torrent.parser

import com.turbo.download.torrent.model.ParsedTorrentMetadata
import com.turbo.download.torrent.model.TorrentFileEntry
import java.io.ByteArrayOutputStream
import java.net.URLDecoder
import java.nio.charset.StandardCharsets
import java.security.MessageDigest

class TorrentParseException(message: String, cause: Throwable? = null) : Exception(message, cause)

/**
 * Pure-Kotlin BEP-3 Bencode & BEP-9 Magnet URI parser with strict validation,
 * SHA-1 info-hash calculation, and path-traversal sanitization.
 * Works identically on Android devices and JVM unit tests with zero native JNI requirements.
 */
object TorrentMetadataParser {

    private const val MAX_TORRENT_FILE_BYTES = 16 * 1024 * 1024 // 16 MB safety bound
    private const val MAX_BENCODE_DEPTH = 32
    private const val MAX_FILE_COUNT = 25_000

    fun isMagnetUri(raw: String?): Boolean {
        val trimmed = raw?.trim() ?: return false
        return trimmed.startsWith("magnet:?", ignoreCase = true)
    }

    fun extractMagnetFromText(text: String?): String? {
        if (text.isNullOrBlank()) return null
        val match = Regex("magnet:\\?[^\\s\"'<>]+", RegexOption.IGNORE_CASE).find(text)
        return match?.value?.trimEnd('.', ',', ')', ']', ';')
    }

    fun looksLikeBencodeTorrent(headerBytes: ByteArray): Boolean {
        if (headerBytes.size < 12) return false
        if (headerBytes[0].toInt() != 'd'.code) return false
        val ascii = String(headerBytes, 0, minOf(headerBytes.size, 256), StandardCharsets.ISO_8859_1)
        return ascii.contains("4:info") || ascii.contains("8:announce") || ascii.contains("13:announce-list")
    }

    fun parseMagnetUri(rawUri: String): ParsedTorrentMetadata {
        val uri = rawUri.trim()
        if (!isMagnetUri(uri)) {
            throw TorrentParseException("Invalid magnet link: must begin with magnet:?")
        }
        val query = uri.substringAfter('?', "")
        if (query.isBlank()) {
            throw TorrentParseException("Magnet link is missing parameters.")
        }

        var infoHashHex: String? = null
        var displayName: String? = null
        var exactLength: Long = 0L
        val trackers = LinkedHashSet<String>()

        for (pair in query.split('&')) {
            if (pair.isBlank()) continue
            val key = pair.substringBefore('=').lowercase()
            val rawValue = pair.substringAfter('=', "")
            val value = runCatching { URLDecoder.decode(rawValue, "UTF-8") }.getOrDefault(rawValue).trim()
            when (key) {
                "xt" -> {
                    val hash = extractBtihHex(value)
                    if (hash != null && infoHashHex == null) {
                        infoHashHex = hash
                    }
                }
                "dn" -> if (value.isNotBlank()) displayName = sanitizeSingleComponent(value)
                "tr" -> if (isAllowedTrackerUrl(value)) trackers.add(value)
                "xl" -> value.toLongOrNull()?.takeIf { it > 0L }?.let { exactLength = it }
            }
        }

        val resolvedHash = infoHashHex
            ?: throw TorrentParseException("Magnet link does not contain a valid BitTorrent info hash (urn:btih).")

        val resolvedName = displayName?.takeIf { it.isNotBlank() } ?: "Torrent ${resolvedHash.take(10)}"

        return ParsedTorrentMetadata(
            infoHash = resolvedHash,
            name = resolvedName,
            totalSizeBytes = exactLength,
            pieceLength = 0L,
            pieceCount = 0,
            files = emptyList(),
            trackers = trackers.toList(),
            isMagnetPendingMetadata = true,
            magnetUri = uri
        )
    }

    fun parseTorrentBytes(bytes: ByteArray): ParsedTorrentMetadata {
        if (bytes.isEmpty()) {
            throw TorrentParseException("Torrent file is empty.")
        }
        if (bytes.size > MAX_TORRENT_FILE_BYTES) {
            throw TorrentParseException("Torrent file exceeds maximum safe size (16 MB).")
        }

        val reader = BencodeReader(bytes)
        val root = reader.readValue(depth = 0) as? BValue.Dict
            ?: throw TorrentParseException("Malformed torrent file: top-level bencode dictionary missing.")

        val infoDict = root.entries["info"] as? BValue.Dict
            ?: throw TorrentParseException("Malformed torrent file: missing 'info' dictionary.")

        val infoStart = infoDict.startOffset
        val infoEnd = infoDict.endOffset
        if (infoStart < 0 || infoEnd <= infoStart || infoEnd > bytes.size) {
            throw TorrentParseException("Malformed torrent file: invalid 'info' byte bounds.")
        }

        val infoHash = sha1Hex(bytes, infoStart, infoEnd - infoStart)

        val pieceLength = (infoDict.entries["piece length"] as? BValue.IntVal)?.value
            ?.takeIf { it > 0L }
            ?: throw TorrentParseException("Malformed torrent file: missing or invalid piece length.")

        val piecesBytes = (infoDict.entries["pieces"] as? BValue.Bytes)?.data
            ?: throw TorrentParseException("Malformed torrent file: missing piece hashes.")
        if (piecesBytes.isEmpty() || piecesBytes.size % 20 != 0) {
            throw TorrentParseException("Malformed torrent file: invalid piece hash table length (${piecesBytes.size}).")
        }
        val pieceCount = piecesBytes.size / 20

        val rawName = (infoDict.entries["name.utf-8"] as? BValue.Bytes)?.asUtf8()
            ?: (infoDict.entries["name"] as? BValue.Bytes)?.asUtf8()
            ?: "torrent_${infoHash.take(8)}"
        val safeRootName = sanitizeSingleComponent(rawName)

        val files = mutableListOf<TorrentFileEntry>()
        val filesList = infoDict.entries["files"] as? BValue.ListVal
        if (filesList != null) {
            if (filesList.items.isEmpty()) {
                throw TorrentParseException("Malformed multi-file torrent: file list is empty.")
            }
            if (filesList.items.size > MAX_FILE_COUNT) {
                throw TorrentParseException("Torrent contains too many files (${filesList.items.size}).")
            }
            filesList.items.forEachIndexed { idx, item ->
                val fDict = item as? BValue.Dict
                    ?: throw TorrentParseException("Malformed file entry at index $idx.")
                val length = (fDict.entries["length"] as? BValue.IntVal)?.value
                    ?.takeIf { it >= 0L }
                    ?: throw TorrentParseException("Missing or negative file size at index $idx.")
                val pathList = (fDict.entries["path.utf-8"] as? BValue.ListVal)
                    ?: (fDict.entries["path"] as? BValue.ListVal)
                    ?: throw TorrentParseException("Missing file path segments at index $idx.")

                val segments = pathList.items.map { seg ->
                    (seg as? BValue.Bytes)?.asUtf8()
                        ?: throw TorrentParseException("Invalid path segment at file index $idx.")
                }
                val safeRelative = sanitizeTorrentRelativePath(segments)
                files.add(
                    TorrentFileEntry(
                        index = idx,
                        relativePath = safeRelative,
                        sizeBytes = length,
                        selected = true
                    )
                )
            }
        } else {
            val singleLength = (infoDict.entries["length"] as? BValue.IntVal)?.value
                ?.takeIf { it >= 0L }
                ?: throw TorrentParseException("Malformed single-file torrent: missing 'length'.")
            files.add(
                TorrentFileEntry(
                    index = 0,
                    relativePath = safeRootName,
                    sizeBytes = singleLength,
                    selected = true
                )
            )
        }

        val totalSize = files.fold(0L) { acc, f ->
            val next = acc + f.sizeBytes
            if (next < acc) throw TorrentParseException("Torrent total size overflow.")
            next
        }

        val trackers = LinkedHashSet<String>()
        (root.entries["announce"] as? BValue.Bytes)?.asUtf8()?.trim()?.let { tr ->
            if (isAllowedTrackerUrl(tr)) trackers.add(tr)
        }
        (root.entries["announce-list"] as? BValue.ListVal)?.items?.forEach { tier ->
            (tier as? BValue.ListVal)?.items?.forEach { entry ->
                (entry as? BValue.Bytes)?.asUtf8()?.trim()?.let { tr ->
                    if (isAllowedTrackerUrl(tr)) trackers.add(tr)
                }
            }
        }

        val comment = (root.entries["comment.utf-8"] as? BValue.Bytes)?.asUtf8()
            ?: (root.entries["comment"] as? BValue.Bytes)?.asUtf8()
        val createdBy = (root.entries["created by"] as? BValue.Bytes)?.asUtf8()
        val isPrivate = (infoDict.entries["private"] as? BValue.IntVal)?.value == 1L

        return ParsedTorrentMetadata(
            infoHash = infoHash,
            name = safeRootName,
            totalSizeBytes = totalSize,
            pieceLength = pieceLength,
            pieceCount = pieceCount,
            files = files,
            trackers = trackers.toList(),
            comment = comment?.take(400),
            createdBy = createdBy?.take(120),
            isPrivate = isPrivate,
            isMagnetPendingMetadata = false,
            rawTorrentBytes = bytes
        )
    }

    /**
     * Strictly prevents directory traversal attacks (../, absolute roots, null bytes, Windows drive prefixes).
     */
    fun sanitizeTorrentRelativePath(rawSegments: List<String>): String {
        if (rawSegments.isEmpty()) {
            throw TorrentParseException("Torrent file entry contains empty path.")
        }
        val cleanSegments = mutableListOf<String>()
        for (raw in rawSegments) {
            if (raw.contains('\u0000')) {
                throw TorrentParseException("Unsafe null byte detected in torrent file path.")
            }
            val splitParts = raw.replace('\\', '/').split('/')
            for (part in splitParts) {
                val trimmed = part.trim()
                if (trimmed.isEmpty() || trimmed == ".") continue
                if (trimmed == "..") {
                    throw TorrentParseException("Path traversal ('..') rejected in torrent metadata.")
                }
                if (trimmed.matches(Regex("^[A-Za-z]:.*"))) {
                    throw TorrentParseException("Absolute drive path rejected in torrent metadata.")
                }
                cleanSegments.add(sanitizeSingleComponent(trimmed))
            }
        }
        if (cleanSegments.isEmpty()) {
            throw TorrentParseException("Torrent file path resolved to empty path.")
        }
        return cleanSegments.joinToString("/")
    }

    fun sanitizeSingleComponent(raw: String): String {
        val cleaned = raw
            .replace('\u0000', '_')
            .replace('/', '_')
            .replace('\\', '_')
            .replace(Regex("[\\x00-\\x1F:*?\"<>|]"), "_")
            .trim()
            .trimStart('.')
        return cleaned.ifBlank { "file" }.take(180)
    }

    fun isAllowedTrackerUrl(url: String): Boolean {
        val lower = url.lowercase()
        return lower.startsWith("http://") ||
            lower.startsWith("https://") ||
            lower.startsWith("udp://") ||
            lower.startsWith("wss://")
    }

    fun extractBtihHex(xtValue: String): String? {
        val prefix = "urn:btih:"
        if (!xtValue.startsWith(prefix, ignoreCase = true)) return null
        val hashPart = xtValue.substring(prefix.length).trim()
        if (hashPart.length == 40 && hashPart.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }) {
            return hashPart.lowercase()
        }
        if (hashPart.length == 32) {
            val decoded = decodeBase32(hashPart) ?: return null
            if (decoded.size == 20) {
                return decoded.joinToString("") { "%02x".format(it) }
            }
        }
        return null
    }

    private fun decodeBase32(input: String): ByteArray? {
        val alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567"
        val clean = input.uppercase().trimEnd('=')
        val out = ByteArrayOutputStream()
        var buffer = 0
        var bitsLeft = 0
        for (ch in clean) {
            val valIdx = alphabet.indexOf(ch)
            if (valIdx < 0) return null
            buffer = (buffer shl 5) or valIdx
            bitsLeft += 5
            if (bitsLeft >= 8) {
                bitsLeft -= 8
                out.write((buffer shr bitsLeft) and 0xFF)
            }
        }
        return out.toByteArray()
    }

    private fun sha1Hex(data: ByteArray, offset: Int, length: Int): String {
        val md = MessageDigest.getInstance("SHA-1")
        md.update(data, offset, length)
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    /**
     * Encodes a valid BEP-3 single-file or multi-file .torrent payload (useful for verification & unit testing).
     */
    fun buildValidTorrentBytes(
        name: String,
        files: List<Pair<List<String>, Long>>,
        pieceLength: Long = 262_144L,
        trackers: List<String> = listOf("udp://tracker.opentrackr.org:1337/announce"),
        comment: String? = null
    ): ByteArray {
        val totalBytes = files.sumOf { it.second }.coerceAtLeast(1L)
        val pieceCount = ((totalBytes + pieceLength - 1L) / pieceLength).toInt().coerceAtLeast(1)
        val pieces = ByteArray(pieceCount * 20) { ((it * 31) and 0xFF).toByte() }

        val out = ByteArrayOutputStream()
        fun writeStr(s: String) {
            val b = s.toByteArray(StandardCharsets.UTF_8)
            out.write("${b.size}:".toByteArray(StandardCharsets.US_ASCII))
            out.write(b)
        }
        fun writeBytes(b: ByteArray) {
            out.write("${b.size}:".toByteArray(StandardCharsets.US_ASCII))
            out.write(b)
        }
        fun writeInt(v: Long) {
            out.write("i${v}e".toByteArray(StandardCharsets.US_ASCII))
        }

        out.write('d'.code)
        if (trackers.isNotEmpty()) {
            writeStr("announce")
            writeStr(trackers.first())
            if (trackers.size > 1) {
                writeStr("announce-list")
                out.write('l'.code)
                trackers.forEach { tr ->
                    out.write('l'.code)
                    writeStr(tr)
                    out.write('e'.code)
                }
                out.write('e'.code)
            }
        }
        if (!comment.isNullOrBlank()) {
            writeStr("comment")
            writeStr(comment)
        }
        writeStr("info")
        out.write('d'.code)
        if (files.size == 1 && files.first().first.size == 1) {
            writeStr("length")
            writeInt(files.first().second)
            writeStr("name")
            writeStr(name)
            writeStr("piece length")
            writeInt(pieceLength)
            writeStr("pieces")
            writeBytes(pieces)
        } else {
            writeStr("files")
            out.write('l'.code)
            files.forEach { (pathSegs, size) ->
                out.write('d'.code)
                writeStr("length")
                writeInt(size)
                writeStr("path")
                out.write('l'.code)
                pathSegs.forEach { seg -> writeStr(seg) }
                out.write('e'.code)
                out.write('e'.code)
            }
            out.write('e'.code)
            writeStr("name")
            writeStr(name)
            writeStr("piece length")
            writeInt(pieceLength)
            writeStr("pieces")
            writeBytes(pieces)
        }
        out.write('e'.code)
        out.write('e'.code)
        return out.toByteArray()
    }

    private sealed class BValue {
        data class IntVal(val value: Long) : BValue()
        data class Bytes(val data: ByteArray) : BValue() {
            fun asUtf8(): String = String(data, StandardCharsets.UTF_8)
        }
        data class ListVal(val items: List<BValue>) : BValue()
        data class Dict(
            val entries: Map<String, BValue>,
            val startOffset: Int,
            val endOffset: Int
        ) : BValue()
    }

    private class BencodeReader(private val data: ByteArray) {
        private var pos = 0

        fun readValue(depth: Int): BValue {
            if (depth > MAX_BENCODE_DEPTH) {
                throw TorrentParseException("Malformed torrent file: bencode nesting too deep.")
            }
            if (pos >= data.size) {
                throw TorrentParseException("Unexpected end of torrent file.")
            }
            return when (val ch = data[pos].toInt().toChar()) {
                'i' -> readInt()
                'l' -> readList(depth + 1)
                'd' -> readDict(depth + 1)
                in '0'..'9' -> readBytes()
                else -> throw TorrentParseException("Invalid bencode token '$ch' at offset $pos.")
            }
        }

        private fun readInt(): BValue.IntVal {
            pos++ // skip 'i'
            val endIdx = indexOfByte('e'.code.toByte(), pos)
                ?: throw TorrentParseException("Unterminated integer in torrent file.")
            val str = String(data, pos, endIdx - pos, StandardCharsets.US_ASCII)
            pos = endIdx + 1
            val value = str.toLongOrNull()
                ?: throw TorrentParseException("Invalid integer '$str' in torrent file.")
            return BValue.IntVal(value)
        }

        private fun readBytes(): BValue.Bytes {
            val colonIdx = indexOfByte(':'.code.toByte(), pos)
                ?: throw TorrentParseException("Malformed byte string length in torrent file.")
            val lenStr = String(data, pos, colonIdx - pos, StandardCharsets.US_ASCII)
            val len = lenStr.toIntOrNull()
                ?: throw TorrentParseException("Invalid byte string length '$lenStr'.")
            if (len < 0 || colonIdx + 1 + len > data.size) {
                throw TorrentParseException("Truncated byte string in torrent file.")
            }
            val start = colonIdx + 1
            val slice = data.copyOfRange(start, start + len)
            pos = start + len
            return BValue.Bytes(slice)
        }

        private fun readList(depth: Int): BValue.ListVal {
            pos++ // skip 'l'
            val items = mutableListOf<BValue>()
            while (pos < data.size && data[pos].toInt() != 'e'.code) {
                items.add(readValue(depth))
            }
            if (pos >= data.size) {
                throw TorrentParseException("Unterminated bencode list.")
            }
            pos++ // skip 'e'
            return BValue.ListVal(items)
        }

        private fun readDict(depth: Int): BValue.Dict {
            val startOffset = pos
            pos++ // skip 'd'
            val entries = LinkedHashMap<String, BValue>()
            while (pos < data.size && data[pos].toInt() != 'e'.code) {
                val key = readBytes().asUtf8()
                val value = readValue(depth)
                entries[key] = value
            }
            if (pos >= data.size) {
                throw TorrentParseException("Unterminated bencode dictionary.")
            }
            pos++ // skip 'e'
            return BValue.Dict(entries = entries, startOffset = startOffset, endOffset = pos)
        }

        private fun indexOfByte(target: Byte, from: Int): Int? {
            for (i in from until data.size) {
                if (data[i] == target) return i
            }
            return null
        }
    }
}
