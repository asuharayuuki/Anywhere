package app.anywhere.core.state

import app.anywhere.App
import app.anywhere.R
import app.anywhere.boot.BootReset
import app.anywhere.core.Messages
import app.anywhere.core.Prefs
import app.anywhere.core.Sessions
import app.anywhere.core.backend.DenyReason
import app.anywhere.core.backend.ShizukuBackend
import app.anywhere.core.proxy.SystemProxy
import app.anywhere.core.xray.ConfigError
import app.anywhere.core.xray.ConfigInspector
import app.anywhere.core.xray.RemoteStatus
import app.anywhere.core.xray.XrayOps
import app.anywhere.tile.Tiles
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import rikka.shizuku.Shizuku

/**
 * The only place that decides the connection status. The tile only shows what this pushes.
 */
object Controller {
    private val ctx get() = App.context
    private val mutex = Mutex()
    private var lastRemote: RemoteStatus? = null

    private val _status = MutableStateFlow<Status>(Status.Checking(Prefs.backend))
    val status: StateFlow<Status> = _status

    init {
        Shizuku.addRequestPermissionResultListener { _, _ ->
            App.scope.launch { refresh(pushTile = false) }
        }
    }

    /**
     * Runs [block] in the app's scope. Leaving the screen that asked for it cancels only the
     * waiting; otherwise the result would never be published and the status would stay "working".
     */
    private suspend fun <T> detached(block: suspend () -> T): T = App.scope.async { block() }.await()

    /** Re-reads the state. [pushTile]: also update the tile (only when the main screen opens). */
    suspend fun refresh(pushTile: Boolean) = detached {
        mutex.withLock {
            val st = run(showChecking = true) {
                it.trimLog()
                evaluate(it)
            }
            publish(st, pushTile)
        }
    }

    suspend fun connect(): Status = exclusive { doConnect(it) }

    suspend fun disconnect(): Status = exclusive { doDisconnect(it) }

    suspend fun reconnect(): Status = exclusive {
        doDisconnect(it)
        doConnect(it)
    }

    /** http_proxy changed while the screen is showing: re-derive without a new session. */
    fun onProxyChanged() {
        if (mutex.isLocked) return
        val r = lastRemote ?: return
        _status.value = StatusRules.derive(r.running, r.bin, SystemProxy.read(ctx), Prefs.lastPort)
    }

    fun requestShizukuPermission() {
        if (!ShizukuBackend.requestPermission()) Messages.post(R.string.perm_shizuku_not_running)
    }

    suspend fun grantSecureSettings(): Boolean {
        val ok = Sessions.withOps { it.grantSecureSettings(ctx.packageName) } ?: return false
        val granted = ok && SystemProxy.hasSecureSettings(ctx)
        Messages.post(if (granted) R.string.msg_granted else R.string.msg_grant_failed)
        return granted
    }

    private suspend fun exclusive(op: (XrayOps) -> Status): Status = detached {
        mutex.withLock {
            _status.value = Status.Busy
            val st = run(showChecking = false, op)
            // A connection change made in the app: update the tile.
            publish(st, pushTile = true)
            st
        }
    }

    private suspend fun run(showChecking: Boolean, op: (XrayOps) -> Status): Status {
        val type = Prefs.backend
        // Only show "checking" if it takes a while (a root prompt, Shizuku starting up).
        val checking = if (showChecking) {
            App.scope.launch {
                delay(400)
                _status.value = Status.Checking(type)
            }
        } else {
            null
        }
        try {
            return Sessions.withSession(
                type,
                onDenied = { reason ->
                    if (!showChecking) Messages.post(Sessions.denyMessage(reason))
                    withContext(Dispatchers.IO) { withoutBackend(reason) }
                },
                block = { op(it) },
            )
        } finally {
            checking?.cancel()
        }
    }

    private fun publish(st: Status, pushTile: Boolean) {
        _status.value = st
        if (pushTile) Tiles.push(ctx, st)
    }

    private fun withoutBackend(reason: DenyReason): Status {
        lastRemote = null
        val proxy = SystemProxy.read(ctx)
        val listening = proxy != null && SystemProxy.probe(SystemProxy.portOf(proxy) ?: Prefs.lastPort)
        return StatusRules.withoutBackend(reason, proxy, listening)
    }

    private fun evaluate(ops: XrayOps, remote: RemoteStatus = ops.status()): Status {
        lastRemote = remote
        val st = StatusRules.derive(remote.running, remote.bin, SystemProxy.read(ctx), Prefs.lastPort)
        if (st == Status.Connected) BootReset.markProxySet(ctx)
        return st
    }

    /** Xray first, then http_proxy. */
    private fun doConnect(ops: XrayOps): Status {
        if (!ops.ensureDir()) {
            Messages.post(R.string.msg_install_failed)
            return evaluate(ops)
        }
        ops.ensureConfig()
        var remote = ops.status()
        if (!remote.bin) {
            Messages.post(R.string.status_not_installed)
            return evaluate(ops, remote)
        }
        val text = ops.read(XrayOps.CONFIG)
        if (text == null) {
            Messages.post(R.string.msg_no_config)
            return evaluate(ops, remote)
        }
        val inspection = ConfigInspector.inspect(text)
        inspection.error?.let {
            Messages.post(configErrorMessage(it))
            return evaluate(ops, remote)
        }
        if (inspection.needsGeosite && !remote.geosite) {
            Messages.post(R.string.msg_geosite_missing)
            return evaluate(ops, remote)
        }
        if (inspection.needsGeoip && !remote.geoip) {
            Messages.post(R.string.msg_geoip_missing)
            return evaluate(ops, remote)
        }
        val port = inspection.port!!

        // Running, but not on this port (the config changed): restart it.
        if (remote.running && (port != Prefs.lastPort || !SystemProxy.probe(port))) {
            ops.stop()
            remote = remote.copy(running = false)
        }
        if (!remote.running) {
            // Something answers although Xray is not running: the port belongs to another app.
            if (SystemProxy.probe(port)) {
                Messages.post(R.string.msg_port_in_use, port)
                return evaluate(ops)
            }
            ops.start()
            if (!waitForPort(ops, port)) {
                val reason = ops.logTail().lines().lastOrNull { it.isNotBlank() }?.trim().orEmpty()
                ops.stop()
                Messages.post(R.string.msg_start_failed, reason)
                return evaluate(ops)
            }
        }
        Prefs.lastPort = port
        BootReset.markProxySet(ctx)
        if (!ops.setProxy(port)) Messages.post(R.string.msg_proxy_failed)
        if (inspection.nonLoopback) Messages.post(R.string.msg_config_non_loopback)
        return evaluate(ops)
    }

    /** http_proxy first, then Xray. */
    private fun doDisconnect(ops: XrayOps): Status {
        ops.clearProxy()
        if (!ops.stop()) Messages.post(R.string.msg_stop_failed)
        return evaluate(ops)
    }

    private fun waitForPort(ops: XrayOps, port: Int): Boolean {
        repeat(50) { i ->
            if (SystemProxy.probe(port, 100)) return ops.status().running
            if (i % 10 == 9 && !ops.status().running) return false
            Thread.sleep(100)
        }
        return SystemProxy.probe(port) && ops.status().running
    }

    fun configErrorMessage(e: ConfigError): Int = when (e) {
        ConfigError.SYNTAX -> R.string.msg_config_syntax
        ConfigError.NO_INBOUND -> R.string.msg_config_no_inbound
        ConfigError.BAD_PORT -> R.string.msg_config_bad_port
    }
}
