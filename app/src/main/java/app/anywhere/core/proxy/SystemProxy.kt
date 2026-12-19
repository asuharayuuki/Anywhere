package app.anywhere.core.proxy

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.provider.Settings
import java.net.InetSocketAddress
import java.net.Socket

object SystemProxy {
    const val KEY = "http_proxy"
    const val HOST = "127.0.0.1"

    /** "Cleared" value: `settings delete` may not take effect until a reboot on some devices. */
    const val CLEARED = ":0"

    /** The current global http_proxy, or null when it is unset or cleared. Needs no permission. */
    fun read(context: Context): String? = normalize(Settings.Global.getString(context.contentResolver, KEY))

    fun normalize(value: String?): String? = value?.trim()?.takeIf { it.isNotEmpty() && it != CLEARED }

    fun endpoint(port: Int) = "$HOST:$port"

    fun portOf(value: String): Int? = value.substringAfterLast(':', "").toIntOrNull()?.takeIf { it in 1..65535 }

    /** True if something accepts TCP connections on 127.0.0.1:[port]. Blocks for up to [timeoutMs]. */
    fun probe(port: Int, timeoutMs: Int = 200): Boolean = try {
        Socket().use { it.connect(InetSocketAddress(HOST, port), timeoutMs) }
        true
    } catch (_: Exception) {
        false
    }

    fun hasSecureSettings(context: Context): Boolean =
        context.checkSelfPermission(Manifest.permission.WRITE_SECURE_SETTINGS) == PackageManager.PERMISSION_GRANTED

    /** The only use of WRITE_SECURE_SETTINGS: the boot reset. */
    fun clearWithSecureSettings(context: Context): Boolean = try {
        Settings.Global.putString(context.contentResolver, KEY, CLEARED)
    } catch (_: SecurityException) {
        false
    }
}
