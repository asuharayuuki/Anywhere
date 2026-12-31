package app.anywhere.core.xray

import app.anywhere.core.proxy.SystemProxy
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener

enum class ConfigError { SYNTAX, NO_INBOUND, BAD_PORT }

data class Inspection(
    val port: Int?,
    val error: ConfigError?,
    /** The inbound also accepts connections from outside the device. */
    val nonLoopback: Boolean = false,
    val needsGeosite: Boolean = false,
    val needsGeoip: Boolean = false,
)

/**
 * Finds the inbound http_proxy will point at: the first `mixed` or `http` inbound reachable
 * on 127.0.0.1. Xray itself accepts comments in JSON; so does JSONTokener.
 */
object ConfigInspector {
    private val WILDCARDS = setOf("", "0.0.0.0", "::", "[::]")

    fun inspect(text: String): Inspection {
        val root = try {
            JSONTokener(text).nextValue() as? JSONObject
        } catch (_: Exception) {
            null
        } ?: return Inspection(null, ConfigError.SYNTAX)

        val needsGeosite = mentions(root, "geosite:")
        val needsGeoip = mentions(root, "geoip:")
        val inbounds = root.opt("inbounds") as? JSONArray
            ?: return Inspection(null, ConfigError.NO_INBOUND, needsGeosite = needsGeosite, needsGeoip = needsGeoip)

        var badPort = false
        for (i in 0 until inbounds.length()) {
            val inbound = inbounds.opt(i) as? JSONObject ?: continue
            val protocol = inbound.optString("protocol").lowercase()
            if (protocol != "mixed" && protocol != "http") continue
            val listen = inbound.optString("listen").trim()
            val loopback = listen == SystemProxy.HOST
            if (!loopback && listen !in WILDCARDS) continue
            val port = portOf(inbound.opt("port"))
            if (port == null) {
                badPort = true
                continue
            }
            return Inspection(port, null, !loopback, needsGeosite, needsGeoip)
        }
        return Inspection(
            null,
            if (badPort) ConfigError.BAD_PORT else ConfigError.NO_INBOUND,
            needsGeosite = needsGeosite,
            needsGeoip = needsGeoip,
        )
    }

    /** Looks at keys and string values only, so a rule that is commented out does not count. */
    private fun mentions(node: Any?, prefix: String): Boolean = when (node) {
        is JSONObject -> node.keys().asSequence().any { prefix in it || mentions(node.opt(it), prefix) }
        is JSONArray -> (0 until node.length()).any { mentions(node.opt(it), prefix) }
        is String -> prefix in node
        else -> false
    }

    private fun portOf(value: Any?): Int? = when (value) {
        is Int -> value
        is Number -> value.toDouble().takeIf { it % 1.0 == 0.0 }?.toInt()
        is String -> value.trim().toIntOrNull()
        else -> null
    }?.takeIf { it in 1..65535 }
}
