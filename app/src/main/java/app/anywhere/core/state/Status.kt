package app.anywhere.core.state

import app.anywhere.core.backend.BackendType
import app.anywhere.core.backend.DenyReason
import app.anywhere.core.proxy.SystemProxy

sealed interface Status {
    data class Checking(val backend: BackendType) : Status
    data object Busy : Status
    data object Connected : Status
    data object Disconnected : Status

    /** Xray stopped, http_proxy still set. */
    data object Error01 : Status

    /** Xray running, http_proxy not pointing at it. */
    data object Error10 : Status
    data class NoPermission(val reason: DenyReason) : Status
    data object NotInstalled : Status
}

/** States in which Xray is known to be running. */
val Status.xrayRunning: Boolean get() = this == Status.Connected || this == Status.Error10

object StatusRules {
    /**
     * The status from what the backend saw (running, bin) and the current http_proxy.
     * Error codes read as two bits: Xray running, then proxy set.
     */
    fun derive(running: Boolean, bin: Boolean, proxy: String?, port: Int): Status = when {
        !running && proxy != null -> Status.Error01
        !running && !bin -> Status.NotInstalled
        running && proxy != SystemProxy.endpoint(port) -> Status.Error10
        running -> Status.Connected
        else -> Status.Disconnected
    }

    /**
     * Without a backend: a stale http_proxy is still worth reporting, as it breaks the
     * device's network. [listening] says whether its port accepts connections.
     */
    fun withoutBackend(reason: DenyReason, proxy: String?, listening: Boolean): Status =
        if (proxy != null && !listening) Status.Error01 else Status.NoPermission(reason)
}
