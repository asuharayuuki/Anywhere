package app.anywhere.core.update

import android.os.Build

/** Checked on 2026-12-19 against the latest releases of both repositories. */
enum class ChecksumFormat(val suffix: String) {
    /** Xray-core: lines like `SHA2-256= <hex>`. */
    DGST(".dgst"),

    /** Loyalsoldier/v2ray-rules-dat: `<hex>  <file name>`. */
    SHA256SUM(".sha256sum"),
}

enum class UrlKind { CHECK, DOWNLOAD, CHECKSUM }

private const val XRAY_API = "https://api.github.com/repos/XTLS/Xray-core/releases/latest"
private const val XRAY_DOWNLOAD = "https://github.com/XTLS/Xray-core/releases/download/{tag}/Xray-{arch}.zip"
private const val RULES_API = "https://api.github.com/repos/Loyalsoldier/v2ray-rules-dat/releases/latest"
private const val RULES_DOWNLOAD = "https://github.com/Loyalsoldier/v2ray-rules-dat/releases/download/{tag}"

/** The nine URLs (three per component) are the only addresses the app ever connects to. */
enum class Component(
    val key: String,
    val displayName: String,
    val fileName: String,
    val checksumFormat: ChecksumFormat,
    private val checkUrl: String,
    private val downloadUrl: String,
) {
    XRAY("xray", "Xray", "xray", ChecksumFormat.DGST, XRAY_API, XRAY_DOWNLOAD),
    GEOSITE("geosite", "Geosite", "geosite.dat", ChecksumFormat.SHA256SUM, RULES_API, "$RULES_DOWNLOAD/geosite.dat"),
    GEOIP("geoip", "GeoIP", "geoip.dat", ChecksumFormat.SHA256SUM, RULES_API, "$RULES_DOWNLOAD/geoip.dat"),
    ;

    fun defaultUrl(kind: UrlKind): String = when (kind) {
        UrlKind.CHECK -> checkUrl
        UrlKind.DOWNLOAD -> downloadUrl
        UrlKind.CHECKSUM -> downloadUrl + checksumFormat.suffix
    }
}

object UrlTemplate {
    const val TAG = "{tag}"
    const val ARCH = "{arch}"

    fun needsTag(url: String) = url.contains(TAG)

    /** Fills {arch} and {tag}. Throws if the URL has {tag} and [tag] is null. */
    fun expand(url: String, tag: String?, arch: String = Arch.current): String {
        require(tag != null || !needsTag(url)) { "{tag} without a tag" }
        val withArch = url.trim().replace(ARCH, arch)
        return if (tag != null) withArch.replace(TAG, tag) else withArch
    }
}

object Arch {
    val current: String by lazy { forAbi(Build.SUPPORTED_ABIS.firstOrNull()) }

    /** Xray publishes Android builds for arm64 and amd64 only; 32-bit uses the Linux builds. */
    fun forAbi(abi: String?): String = when (abi) {
        "x86_64" -> "android-amd64"
        "armeabi-v7a" -> "linux-arm32-v7a"
        "x86" -> "linux-32"
        else -> "android-arm64-v8a"
    }
}
