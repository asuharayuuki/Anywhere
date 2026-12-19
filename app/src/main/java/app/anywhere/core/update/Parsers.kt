package app.anywhere.core.update

import org.json.JSONObject

object Checksums {
    private val HEX64 = Regex("^[0-9a-fA-F]{64}$")

    /** `SHA2-256= <hex>` among the lines of an Xray .dgst file. */
    fun parseDgst(text: String): String? = text.lineSequence()
        .map { it.trim() }
        .firstOrNull { it.startsWith("SHA2-256=") }
        ?.substringAfter('=')?.trim()
        ?.takeIf { HEX64.matches(it) }?.lowercase()

    /** The first field of the first line of a .sha256sum file. */
    fun parseSha256sum(text: String): String? = text.lineSequence()
        .map { it.trim() }
        .firstOrNull { it.isNotEmpty() }
        ?.split(Regex("\\s+"))?.firstOrNull()
        ?.removePrefix("\\")
        ?.takeIf { HEX64.matches(it) }?.lowercase()

    fun parse(format: ChecksumFormat, text: String): String? = when (format) {
        ChecksumFormat.DGST -> parseDgst(text)
        ChecksumFormat.SHA256SUM -> parseSha256sum(text)
    }

    /** For a pasted value: a bare hash, or the contents of either file. */
    fun parseAny(text: String): String? = parseDgst(text) ?: parseSha256sum(text)
}

/**
 * Reads an update check URL's response:
 * a JSON object with a string `tag_name` (GitHub, Gitea and Forgejo release APIs), or
 * any other text, whose first non-empty line is the version.
 */
object VersionResponse {
    private const val MAX = 64

    fun parse(body: String): String? {
        val t = body.trim()
        if (t.startsWith("{")) {
            return try {
                JSONObject(t).optString("tag_name").trim().takeIf { it.isNotEmpty() && it.length <= MAX }
            } catch (_: Exception) {
                null
            }
        }
        if (t.startsWith("[") || t.startsWith("<")) return null
        val line = t.lineSequence().map { it.trim() }.firstOrNull { it.isNotEmpty() } ?: return null
        return line.takeIf { it.length <= MAX && it.none { c -> c.isWhitespace() } }
    }

    /** "v26.11.9" and "26.11.9" are the same version. */
    fun normalize(version: String): String = version.trim().removePrefix("v").removePrefix("V")

    fun same(a: String, b: String): Boolean = normalize(a) == normalize(b)
}

object XrayVersion {
    /** "Xray 26.11.9 (Xray, Penetrates Everything.) ..." → "26.11.9" */
    fun parse(firstLine: String?): String? {
        val parts = firstLine?.trim()?.split(Regex("\\s+")) ?: return null
        if (parts.size < 2 || parts[0] != "Xray") return null
        return parts[1].takeIf { it.isNotEmpty() }
    }
}
