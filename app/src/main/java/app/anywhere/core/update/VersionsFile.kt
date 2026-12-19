package app.anywhere.core.update

import org.json.JSONObject

/** /data/local/tmp/xray/versions.json: where each installed file came from. */
data class VersionRecord(
    val sha256: String,
    /** "zip" (Xray archive), "bin" (Xray binary) or "dat". */
    val hashOf: String,
    /** The version from the update check URL; null for imported files. */
    val tag: String?,
    /** "download" or "file". */
    val source: String,
    val installedAt: String,
)

class VersionsFile(private val records: Map<String, VersionRecord>) {
    operator fun get(c: Component): VersionRecord? = records[c.key]

    fun with(c: Component, record: VersionRecord) = VersionsFile(records + (c.key to record))

    fun toJson(): String {
        val root = JSONObject()
        for ((key, r) in records) {
            root.put(
                key,
                JSONObject()
                    .put("sha256", r.sha256)
                    .put("hashOf", r.hashOf)
                    .put("tag", r.tag ?: JSONObject.NULL)
                    .put("source", r.source)
                    .put("installedAt", r.installedAt),
            )
        }
        return root.toString(2) + "\n"
    }

    companion object {
        fun parse(text: String?): VersionsFile {
            val root = try {
                text?.let { JSONObject(it) }
            } catch (_: Exception) {
                null
            } ?: return VersionsFile(emptyMap())
            val map = HashMap<String, VersionRecord>()
            for (key in root.keys()) {
                val o = root.optJSONObject(key) ?: continue
                map[key] = VersionRecord(
                    sha256 = o.optString("sha256"),
                    hashOf = o.optString("hashOf"),
                    tag = if (o.isNull("tag")) null else o.optString("tag").ifEmpty { null },
                    source = o.optString("source"),
                    installedAt = o.optString("installedAt"),
                )
            }
            return VersionsFile(map)
        }
    }
}
