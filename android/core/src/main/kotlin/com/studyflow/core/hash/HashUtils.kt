package com.studyflow.core.hash

import com.studyflow.core.model.QuestionOption
import java.security.MessageDigest
import java.util.Locale

object HashUtils {
    val TEXT_SYNC_EXTENSIONS: Set<String> = setOf(
        ".json", ".md", ".txt", ".yml", ".yaml", ".csv"
    )

    val ALLOWED_SYNC_EXTENSIONS: Set<String> = TEXT_SYNC_EXTENSIONS + setOf(
        ".png", ".jpg", ".jpeg", ".webp", ".gif", ".svg"
    )

    private val UTF8_BOM = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte())

    private fun isUnicodeWhitespace(ch: Char): Boolean {
        return Character.isWhitespace(ch) || Character.isSpaceChar(ch)
    }

    private fun isCollapsibleSpace(ch: Char): Boolean {
        return isUnicodeWhitespace(ch) &&
            ch != '\n' &&
            ch != '\u000B' &&
            ch != '\u000C' &&
            ch != '\u0085' &&
            ch != '\u2028' &&
            ch != '\u2029'
    }

    private fun trimUnicode(text: String): String {
        var start = 0
        var end = text.length
        while (start < end && isUnicodeWhitespace(text[start])) {
            start++
        }
        while (end > start && isUnicodeWhitespace(text[end - 1])) {
            end--
        }
        return if (start == 0 && end == text.length) text else text.substring(start, end)
    }

    /**
     * Matches Python hash_utils.normalize_text:
     * replace \r\n and \r with \n, trim, collapse non-newline whitespace runs to a single space.
     */
    fun normalizeText(text: String): String {
        val unified = text.replace("\r\n", "\n").replace("\r", "\n")
        val trimmed = trimUnicode(unified)
        if (trimmed.isEmpty()) return ""
        val sb = StringBuilder(trimmed.length)
        var inSpaceRun = false
        for (ch in trimmed) {
            if (isCollapsibleSpace(ch)) {
                if (!inSpaceRun) {
                    sb.append(' ')
                    inSpaceRun = true
                }
            } else {
                sb.append(ch)
                inSpaceRun = false
            }
        }
        return sb.toString()
    }

    /**
     * Matches Python json.dumps(..., ensure_ascii=False) string escaping byte-for-byte.
     */
    fun jsonEscapeEnsureAsciiFalse(value: String): String {
        val sb = StringBuilder(value.length + 2)
        sb.append('"')
        for (ch in value) {
            when (ch) {
                '"' -> sb.append("\\\"")
                '\\' -> sb.append("\\\\")
                '\b' -> sb.append("\\b")
                '\u000C' -> sb.append("\\f")
                '\n' -> sb.append("\\n")
                '\r' -> sb.append("\\r")
                '\t' -> sb.append("\\t")
                else -> {
                    if (ch.code < 0x20) {
                        sb.append("\\u")
                        val hex = ch.code.toString(16)
                        for (i in hex.length until 4) sb.append('0')
                        sb.append(hex)
                    } else {
                        sb.append(ch)
                    }
                }
            }
        }
        sb.append('"')
        return sb.toString()
    }

    fun sha256Hex(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        val hexChars = CharArray(digest.size * 2)
        val digits = "0123456789abcdef"
        for (i in digest.indices) {
            val v = digest[i].toInt() and 0xFF
            hexChars[i * 2] = digits[v ushr 4]
            hexChars[i * 2 + 1] = digits[v and 0x0F]
        }
        return String(hexChars)
    }

    fun sha256Hex(text: String): String = sha256Hex(text.toByteArray(Charsets.UTF_8))

    /**
     * Matches Python compute_question_hash:
     * json.dumps([course_id, q_type, normalize_text(stem), normalized_options],
     *            ensure_ascii=False, sort_keys=True, separators=(",", ":"))
     */
    fun computeQuestionHash(
        courseId: String,
        qType: String,
        stem: String,
        options: List<QuestionOption>
    ): Pair<String, String> {
        val sb = StringBuilder(256)
        sb.append('[')
        sb.append(jsonEscapeEnsureAsciiFalse(courseId)).append(',')
        sb.append(jsonEscapeEnsureAsciiFalse(qType)).append(',')
        sb.append(jsonEscapeEnsureAsciiFalse(normalizeText(stem))).append(',')
        sb.append('[')
        options.forEachIndexed { index, option ->
            if (index > 0) sb.append(',')
            sb.append("{\"key\":")
            sb.append(jsonEscapeEnsureAsciiFalse(normalizeText(option.key)))
            sb.append(",\"text\":")
            sb.append(jsonEscapeEnsureAsciiFalse(normalizeText(option.text)))
            sb.append('}')
        }
        sb.append("]]")
        val full = sha256Hex(sb.toString())
        return "q_${full.take(12)}" to full
    }

    /**
     * Matches Python compute_doc_hash:
     * SHA-256(relPath.toByteArray(UTF_8) + byteArrayOf(0) + rawBytes)
     */
    fun computeDocHash(relPath: String, rawBytes: ByteArray): Pair<String, String> {
        val pathBytes = relPath.toByteArray(Charsets.UTF_8)
        val digest = MessageDigest.getInstance("SHA-256")
        digest.update(pathBytes)
        digest.update(0.toByte())
        digest.update(rawBytes)
        val hashBytes = digest.digest()
        val full = buildString(hashBytes.size * 2) {
            for (b in hashBytes) {
                val v = b.toInt() and 0xFF
                append("0123456789abcdef"[v ushr 4])
                append("0123456789abcdef"[v and 0x0F])
            }
        }
        return "d_${full.take(12)}" to full
    }

    /**
     * Matches Python compute_kp_hash:
     * SHA-256("$courseId|${normalizeText(kpName).lowercase()}") -> "k_${full.take(10)}"
     */
    fun computeKpHash(courseId: String, kpName: String): String {
        val payload = "$courseId|${normalizeText(kpName).lowercase(Locale.ROOT)}"
        return "k_${sha256Hex(payload).take(10)}"
    }

    fun fileExtensionLower(relPath: String): String {
        val name = relPath.replace('\\', '/').substringAfterLast('/')
        val dot = name.lastIndexOf('.')
        return if (dot > 0) name.substring(dot).lowercase(Locale.ROOT) else ""
    }

    /**
     * Strips leading UTF-8 BOM (EF BB BF) and normalizes CRLF/CR to LF for text extensions.
     */
    fun normalizeSyncBytes(relPath: String, rawBytes: ByteArray): ByteArray {
        val ext = fileExtensionLower(relPath)
        if (ext !in TEXT_SYNC_EXTENSIONS) return rawBytes

        val startOffset = if (
            rawBytes.size >= 3 &&
            rawBytes[0] == UTF8_BOM[0] &&
            rawBytes[1] == UTF8_BOM[1] &&
            rawBytes[2] == UTF8_BOM[2]
        ) 3 else 0

        val out = ByteArray(rawBytes.size - startOffset)
        var outLen = 0
        var i = startOffset
        while (i < rawBytes.size) {
            val b = rawBytes[i]
            if (b == '\r'.code.toByte()) {
                out[outLen++] = '\n'.code.toByte()
                if (i + 1 < rawBytes.size && rawBytes[i + 1] == '\n'.code.toByte()) {
                    i++
                }
            } else {
                out[outLen++] = b
            }
            i++
        }
        return if (outLen == out.size) out else out.copyOf(outLen)
    }

    fun computeSyncFileHash(relPath: String, rawBytes: ByteArray): String {
        return sha256Hex(normalizeSyncBytes(relPath, rawBytes))
    }

    /**
     * Matches Python compute_course_hash:
     * sort entries by POSIX path ascending, concat "$path\u0000$sha\n", SHA-256.
     */
    fun computeCourseHash(fileHashes: Map<String, String>): Pair<String, String> {
        val sorted = fileHashes.entries
            .map { (rel, sha) -> rel.replace('\\', '/') to sha }
            .sortedBy { it.first }
        val payload = buildString {
            for ((path, sha) in sorted) {
                append(path).append('\u0000').append(sha).append('\n')
            }
        }
        val full = sha256Hex(payload)
        return "c_${full.take(12)}" to full
    }
}
