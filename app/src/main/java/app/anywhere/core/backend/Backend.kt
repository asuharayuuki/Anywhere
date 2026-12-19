package app.anywhere.core.backend

import android.content.Context
import java.io.File

enum class BackendType { ROOT, SHIZUKU }

data class ExecResult(val code: Int, val out: String, val err: String) {
    val ok: Boolean get() = code == 0
}

/**
 * A privileged shell held only for the length of one operation.
 * Every method blocks: call them off the main thread.
 */
interface PrivilegedSession : AutoCloseable {
    fun exec(script: String): ExecResult

    /** Copies a file the app owns to [remotePath]. */
    fun put(src: File, remotePath: String): Boolean

    override fun close()
}

enum class DenyReason {
    ROOT_DENIED,
    SHIZUKU_NOT_RUNNING,
    SHIZUKU_NOT_GRANTED,
    SHIZUKU_TOO_OLD,
    SHIZUKU_BIND_FAILED,
}

sealed interface OpenResult {
    data class Ok(val session: PrivilegedSession) : OpenResult
    data class Denied(val reason: DenyReason) : OpenResult
}

object Backends {
    suspend fun open(context: Context, type: BackendType): OpenResult = when (type) {
        BackendType.ROOT -> RootBackend.open()
        BackendType.SHIZUKU -> ShizukuBackend.open(context)
    }
}
