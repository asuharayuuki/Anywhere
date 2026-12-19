package app.anywhere.core

import app.anywhere.App
import app.anywhere.R
import app.anywhere.core.backend.Backends
import app.anywhere.core.backend.DenyReason
import app.anywhere.core.backend.OpenResult
import app.anywhere.core.xray.XrayOps
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

object Sessions {
    val stageDir: File get() = File(App.context.cacheDir, "stage")

    /**
     * Opens a session with the selected backend, runs [block] on the IO dispatcher and closes
     * the session. Null (after posting why) if the backend is not available.
     */
    suspend fun <T> withOps(block: suspend (XrayOps) -> T): T? {
        return when (val r = Backends.open(App.context, Prefs.backend)) {
            is OpenResult.Denied -> {
                Messages.post(denyMessage(r.reason))
                null
            }
            is OpenResult.Ok -> withContext(Dispatchers.IO) {
                r.session.use { block(XrayOps(it, stageDir)) }
            }
        }
    }

    fun denyMessage(reason: DenyReason): Int = when (reason) {
        DenyReason.ROOT_DENIED -> R.string.perm_root_denied
        DenyReason.SHIZUKU_NOT_RUNNING -> R.string.perm_shizuku_not_running
        DenyReason.SHIZUKU_NOT_GRANTED -> R.string.perm_shizuku_not_granted
        DenyReason.SHIZUKU_TOO_OLD -> R.string.perm_shizuku_too_old
        DenyReason.SHIZUKU_BIND_FAILED -> R.string.perm_shizuku_bind_failed
    }
}
