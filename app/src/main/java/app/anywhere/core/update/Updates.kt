package app.anywhere.core.update

import android.net.Uri
import app.anywhere.App
import app.anywhere.R
import app.anywhere.core.Messages
import app.anywhere.core.Msg
import app.anywhere.core.Prefs
import app.anywhere.core.Sessions
import app.anywhere.core.proxy.SystemProxy
import app.anywhere.core.state.Controller
import app.anywhere.core.state.xrayRunning
import app.anywhere.core.xray.XrayOps
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.security.DigestInputStream
import java.security.MessageDigest
import java.time.Instant
import java.util.zip.ZipInputStream

data class Installed(
    val present: Boolean,
    /** What the settings screen shows: a version, a tag, or "date · hash". */
    val label: String?,
    /** What the update check result is compared with; null if unknown. */
    val version: String?,
)

sealed interface CheckState {
    data object Idle : CheckState
    data object Checking : CheckState
    data object UpToDate : CheckState
    data class Available(val tag: String) : CheckState
    data class Incomparable(val tag: String) : CheckState
    data object NoCheckUrl : CheckState
    data object Unreachable : CheckState
    data object BadResponse : CheckState
    data class Working(val progress: Float?) : CheckState
    data class Failed(val msg: Msg) : CheckState
}

data class ComponentRow(
    val installed: Installed? = null,
    val state: CheckState = CheckState.Idle,
    /** Set by "retry via proxy", so the following update also uses the proxy. */
    val forceProxy: Boolean = false,
)

private class UpdateError(val msg: Msg) : Exception()

/**
 * Update check: GET the update check URL, read a version, compare it with the installed one.
 * Nothing else is contacted, so the check works wherever the user points the URL.
 */
object Updates {
    private val _rows = MutableStateFlow(Component.entries.associateWith { ComponentRow() })
    val rows: StateFlow<Map<Component, ComponentRow>> = _rows
    private val jobs = HashMap<Component, Job>()

    private fun set(c: Component, f: (ComponentRow) -> ComponentRow) =
        _rows.update { it + (c to f(it.getValue(c))) }

    private fun state(c: Component, s: CheckState) = set(c) { it.copy(state = s) }

    fun loadInstalled() {
        App.scope.launch { reloadInstalled() }
    }

    private suspend fun reloadInstalled() {
        val installed = Sessions.withOps { ops -> readInstalled(ops) } ?: return
        _rows.update { m -> m.mapValues { (c, row) -> row.copy(installed = installed[c]) } }
    }

    private fun readInstalled(ops: XrayOps): Map<Component, Installed> {
        val remote = ops.status()
        val versions = VersionsFile.parse(ops.read(XrayOps.VERSIONS))
        return Component.entries.associateWith { c ->
            when (c) {
                Component.XRAY -> if (remote.bin) {
                    val v = XrayVersion.parse(ops.xrayVersion())
                    Installed(true, v?.let { "v" + VersionResponse.normalize(it) } ?: "?", v)
                } else {
                    Installed(false, null, null)
                }
                else -> {
                    val present = if (c == Component.GEOSITE) remote.geosite else remote.geoip
                    if (!present) {
                        Installed(false, null, null)
                    } else {
                        val r = versions[c]
                        val label = r?.tag ?: r?.let { "${it.installedAt.take(10)} · ${it.sha256.take(8)}" }
                            ?: ops.sha256(c.fileName)?.take(8)
                        Installed(true, label, r?.tag)
                    }
                }
            }
        }
    }

    fun checkAll() {
        App.scope.launch {
            reloadInstalled()
            coroutineScope { Component.entries.map { async { check(it, false) } }.awaitAll() }
        }
    }

    fun checkOne(c: Component, forceProxy: Boolean) {
        App.scope.launch { check(c, forceProxy) }
    }

    private suspend fun check(c: Component, forceProxy: Boolean) {
        val url = Prefs.url(c, UrlKind.CHECK)
        if (url.isBlank()) {
            state(c, CheckState.NoCheckUrl)
            return
        }
        set(c) { it.copy(state = CheckState.Checking, forceProxy = forceProxy) }
        val result = withContext(Dispatchers.IO) {
            try {
                val tag = fetchTag(url, proxyPort(forceProxy)) ?: return@withContext CheckState.BadResponse
                compare(c, tag)
            } catch (_: ProxyUnavailableException) {
                CheckState.Failed(Msg(R.string.msg_not_connected))
            } catch (_: IllegalArgumentException) {
                CheckState.Failed(Msg(R.string.url_fail_tag_in_check))
            } catch (_: IOException) {
                CheckState.Unreachable
            }
        }
        state(c, result)
    }

    private fun compare(c: Component, tag: String): CheckState {
        val installed = _rows.value.getValue(c).installed
        return when {
            installed == null -> CheckState.Incomparable(tag)
            !installed.present -> CheckState.Available(tag)
            installed.version == null -> CheckState.Incomparable(tag)
            VersionResponse.same(installed.version, tag) -> CheckState.UpToDate
            else -> CheckState.Available(tag)
        }
    }

    fun update(c: Component) {
        val force = _rows.value.getValue(c).forceProxy
        launchWork(c) { doUpdate(c, force) }
    }

    fun import(c: Component, uri: Uri, pastedHash: String) {
        launchWork(c) { doImport(c, uri, pastedHash) }
    }

    fun cancel(c: Component) {
        jobs[c]?.cancel()
    }

    private fun launchWork(c: Component, work: suspend () -> CheckState) {
        if (jobs[c]?.isActive == true) return
        jobs[c] = App.scope.launch {
            state(c, CheckState.Working(null))
            val result = try {
                withContext(Dispatchers.IO) { work() }
            } catch (e: CancellationException) {
                state(c, CheckState.Idle)
                throw e
            } catch (e: UpdateError) {
                CheckState.Failed(e.msg)
            } catch (_: ProxyUnavailableException) {
                CheckState.Failed(Msg(R.string.msg_not_connected))
            } catch (e: HttpStatusException) {
                CheckState.Failed(Msg(R.string.msg_download_failed, "HTTP ${e.code}"))
            } catch (e: IOException) {
                CheckState.Failed(Msg(R.string.msg_download_failed, e.message ?: e.javaClass.simpleName))
            }
            state(c, result)
            if (result !is CheckState.Failed) {
                reloadInstalled()
                Messages.post(R.string.msg_updated, c.displayName)
                if (Controller.status.value.xrayRunning) Messages.post(R.string.msg_reconnect_to_apply)
            }
        }
    }

    private suspend fun doUpdate(c: Component, forceProxy: Boolean): CheckState {
        val proxy = proxyPort(forceProxy)
        val downloadTemplate = Prefs.url(c, UrlKind.DOWNLOAD)
        val checksumTemplate = Prefs.url(c, UrlKind.CHECKSUM).trim()
        if (downloadTemplate.isBlank()) throw UpdateError(Msg(R.string.url_download_required))

        val row = _rows.value.getValue(c)
        var tag = (row.state as? CheckState.Available)?.tag ?: (row.state as? CheckState.Incomparable)?.tag
        val checkUrl = Prefs.url(c, UrlKind.CHECK)
        if (tag == null && checkUrl.isNotBlank()) {
            tag = fetchTag(checkUrl, proxy) ?: throw UpdateError(Msg(R.string.state_bad_response))
        }
        if (tag == null && (UrlTemplate.needsTag(downloadTemplate) || UrlTemplate.needsTag(checksumTemplate))) {
            throw UpdateError(Msg(R.string.url_fail_needs_tag))
        }
        val downloadUrl = UrlTemplate.expand(downloadTemplate, tag)
        val checksumUrl = checksumTemplate.takeIf { it.isNotEmpty() }?.let { UrlTemplate.expand(it, tag) }

        val file = stageFile(c)
        try {
            var sha: String
            var attempt = 0
            while (true) {
                sha = Http.download(downloadUrl, proxy, file) { p -> state(c, CheckState.Working(p)) }
                if (checksumUrl == null) break
                val expected = Checksums.parse(c.checksumFormat, Http.getText(checksumUrl, proxy))
                    ?: throw UpdateError(Msg(R.string.msg_checksum_format))
                if (expected == sha) break
                // A new release can appear between the two requests: fetch both once more.
                if (++attempt >= 2) throw UpdateError(Msg(R.string.msg_checksum_mismatch))
            }
            install(c, file, sha, tag, "download")
            if (checksumUrl == null) Messages.post(R.string.msg_unverified)
        } finally {
            file.delete()
        }
        return if (tag != null) CheckState.UpToDate else CheckState.Idle
    }

    private suspend fun doImport(c: Component, uri: Uri, pastedHash: String): CheckState {
        val expected = pastedHash.trim().takeIf { it.isNotEmpty() }?.let {
            Checksums.parseAny(it) ?: throw UpdateError(Msg(R.string.msg_checksum_format))
        }
        val file = stageFile(c)
        try {
            val md = MessageDigest.getInstance("SHA-256")
            val input = App.context.contentResolver.openInputStream(uri) ?: throw UpdateError(Msg(R.string.msg_install_failed))
            DigestInputStream(input, md).use { din -> file.outputStream().use { din.copyTo(it) } }
            val sha = md.digest().toHex()
            if (expected != null && expected != sha) throw UpdateError(Msg(R.string.msg_checksum_mismatch))
            install(c, file, sha, null, "file")
            if (expected == null) Messages.post(R.string.msg_unverified)
        } finally {
            file.delete()
        }
        return CheckState.Idle
    }

    /** Installs a verified file and records it in versions.json. */
    private suspend fun install(c: Component, file: File, sha: String, tag: String?, source: String) {
        if (file.length() == 0L) throw UpdateError(Msg(R.string.msg_empty_file))
        val done = Sessions.withOps { ops ->
            if (!ops.ensureDir()) throw UpdateError(Msg(R.string.msg_install_failed))
            val hashOf = when (c) {
                Component.XRAY -> {
                    val zip = isZip(file)
                    val binary = if (zip) extractXray(file) else file
                    try {
                        if (!ops.installXray(binary)) throw UpdateError(Msg(R.string.msg_bad_binary))
                    } finally {
                        if (zip) binary.delete()
                    }
                    if (zip) "zip" else "bin"
                }
                else -> {
                    if (!ops.install(file, c.fileName, "600")) throw UpdateError(Msg(R.string.msg_install_failed))
                    "dat"
                }
            }
            val record = VersionRecord(sha, hashOf, tag, source, Instant.now().toString())
            ops.writeText(XrayOps.VERSIONS, VersionsFile.parse(ops.read(XrayOps.VERSIONS)).with(c, record).toJson())
        }
        if (done == null) throw UpdateError(Msg(R.string.status_no_permission))
    }

    private fun isZip(file: File): Boolean = file.inputStream().use {
        val b = ByteArray(2)
        it.read(b) == 2 && b[0] == 'P'.code.toByte() && b[1] == 'K'.code.toByte()
    }

    private fun extractXray(zip: File): File {
        ZipInputStream(zip.inputStream()).use { zin ->
            while (true) {
                val entry = zin.nextEntry ?: break
                val name = entry.name.substringAfterLast('/')
                if (!entry.isDirectory && name == "xray") {
                    val out = File(zip.path + ".bin")
                    out.outputStream().use { zin.copyTo(it) }
                    return out
                }
            }
        }
        throw UpdateError(Msg(R.string.msg_bad_binary))
    }

    private fun stageFile(c: Component): File =
        File(Sessions.stageDir.apply { mkdirs() }, "${c.key}-${System.nanoTime()}")

    internal fun fetchTag(checkUrl: String, proxyPort: Int?): String? =
        VersionResponse.parse(Http.getText(UrlTemplate.expand(checkUrl, null), proxyPort))

    /** The proxy port to use, or null for direct. Blocking (probes the port). */
    internal fun proxyPort(force: Boolean): Int? {
        if (!force && !Prefs.downloadViaProxy) return null
        val port = Prefs.lastPort
        if (!SystemProxy.probe(port)) throw ProxyUnavailableException()
        return port
    }
}
