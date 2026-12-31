package app.anywhere.core

import app.anywhere.App
import app.anywhere.R
import app.anywhere.core.backend.BackendType
import app.anywhere.core.backend.Backends
import app.anywhere.core.backend.DenyReason
import app.anywhere.core.backend.OpenResult
import app.anywhere.core.xray.XrayOps
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

object Sessions {
    /**
     * One session at a time: versions.json is read and written back in one, and a short-lived
     * `xray version` or `xray run -test` in one must not look like a running Xray to another.
     */
    private val mutex = Mutex()

    /** Emptied once per process: a process killed during a download leaves its file behind. */
    val stageDir: File by lazy {
        File(App.context.cacheDir, "stage").apply {
            deleteRecursively()
            mkdirs()
        }
    }

    /**
     * Opens a session, runs [block] on the IO dispatcher and closes the session.
     * Opening cannot be cancelled, as an opened session would be lost without being closed.
     * A caller cancelled in the meantime stops before [block]; once started, [block] completes.
     */
    suspend fun <T> withSession(
        type: BackendType,
        onDenied: suspend (DenyReason) -> T,
        block: suspend (XrayOps) -> T,
    ): T = mutex.withLock {
        val caller = currentCoroutineContext()
        withContext(NonCancellable) {
            when (val r = Backends.open(App.context, type)) {
                is OpenResult.Denied -> onDenied(r.reason)
                is OpenResult.Ok -> withContext(Dispatchers.IO) {
                    r.session.use {
                        caller.ensureActive()
                        block(XrayOps(it, stageDir))
                    }
                }
            }
        }
    }

    /** [withSession] with the selected backend. Null (after posting why) if it is not available. */
    suspend fun <T> withOps(block: suspend (XrayOps) -> T): T? = withSession<T?>(
        Prefs.backend,
        onDenied = {
            Messages.post(denyMessage(it))
            null
        },
        block = block,
    )

    fun denyMessage(reason: DenyReason): Int = when (reason) {
        DenyReason.ROOT_DENIED -> R.string.perm_root_denied
        DenyReason.SHIZUKU_NOT_RUNNING -> R.string.perm_shizuku_not_running
        DenyReason.SHIZUKU_NOT_GRANTED -> R.string.perm_shizuku_not_granted
        DenyReason.SHIZUKU_TOO_OLD -> R.string.perm_shizuku_too_old
        DenyReason.SHIZUKU_BIND_FAILED -> R.string.perm_shizuku_bind_failed
    }
}
