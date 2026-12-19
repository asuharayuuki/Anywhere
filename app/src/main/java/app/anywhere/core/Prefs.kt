package app.anywhere.core

import android.content.Context
import android.content.SharedPreferences
import app.anywhere.App
import app.anywhere.core.backend.BackendType
import app.anywhere.core.update.Component
import app.anywhere.core.update.UrlKind

object Prefs {
    const val DEFAULT_PORT = 2080

    private val sp: SharedPreferences by lazy {
        App.context.getSharedPreferences("settings", Context.MODE_PRIVATE)
    }

    var backend: BackendType
        get() = if (sp.getString("backend", null) == "shizuku") BackendType.SHIZUKU else BackendType.ROOT
        set(value) = sp.edit().putString("backend", if (value == BackendType.SHIZUKU) "shizuku" else "root").apply()

    var downloadViaProxy: Boolean
        get() = sp.getBoolean("download_via_proxy", false)
        set(value) = sp.edit().putBoolean("download_via_proxy", value).apply()

    /** The inbound port of the last connect; http_proxy is expected to point at it. */
    var lastPort: Int
        get() = sp.getInt("last_port", DEFAULT_PORT)
        set(value) = sp.edit().putInt("last_port", value).apply()

    /** The stored URL, or the default. An empty string means the user cleared it. */
    fun url(component: Component, kind: UrlKind): String =
        sp.getString(urlKey(component, kind), null) ?: component.defaultUrl(kind)

    fun setUrl(component: Component, kind: UrlKind, value: String) {
        val v = value.trim()
        val e = sp.edit()
        if (v == component.defaultUrl(kind)) e.remove(urlKey(component, kind)) else e.putString(urlKey(component, kind), v)
        e.apply()
    }

    private fun urlKey(component: Component, kind: UrlKind) = "url_${component.key}_${kind.name.lowercase()}"
}
