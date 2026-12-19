package app.anywhere.core.backend

import com.topjohnwu.superuser.Shell
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Opens a new `su` shell for each operation and closes it afterwards, so no root process
 * stays behind. If the app dies mid-operation, `su` reads EOF on its stdin and exits.
 */
object RootBackend {
    suspend fun open(): OpenResult = withContext(Dispatchers.IO) {
        val shell = try {
            Shell.Builder.create().setTimeout(20).build()
        } catch (_: Exception) {
            return@withContext OpenResult.Denied(DenyReason.ROOT_DENIED)
        }
        if (!shell.isRoot) {
            runCatching { shell.close() }
            OpenResult.Denied(DenyReason.ROOT_DENIED)
        } else {
            OpenResult.Ok(RootSession(shell))
        }
    }
}

private class RootSession(private val shell: Shell) : PrivilegedSession {
    override fun exec(script: String): ExecResult {
        val out = ArrayList<String>()
        val err = ArrayList<String>()
        // A subshell keeps `exit` from ending the shell, and /dev/null keeps commands from
        // reading the command stream libsu writes to the shell's stdin.
        val result = shell.newJob().add("(\n$script\n) </dev/null").to(out, err).exec()
        return ExecResult(result.code, out.joinToString("\n"), err.joinToString("\n"))
    }

    override fun put(src: File, remotePath: String): Boolean =
        exec("cat '${src.absolutePath}' > '$remotePath'").ok

    override fun close() {
        runCatching { shell.close() }
    }
}
