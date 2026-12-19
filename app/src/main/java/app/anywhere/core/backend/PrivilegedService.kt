package app.anywhere.core.backend

import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.os.Process
import app.anywhere.IPrivilegedService
import app.anywhere.core.xray.XrayOps
import java.io.File
import java.io.FileOutputStream
import kotlin.concurrent.thread
import kotlin.system.exitProcess

/**
 * The Shizuku user service. Shizuku starts it with app_process in its own process, so it
 * must not use the app's Application or Context.
 */
class PrivilegedService : IPrivilegedService.Stub() {
    override fun destroy() {
        // Only this process exits; Xray runs in its own session and is unaffected.
        exitProcess(0)
    }

    override fun uid(): Int = Process.myUid()

    override fun exec(script: String): Bundle {
        val result = Bundle()
        try {
            val process = ProcessBuilder("sh", "-c", script)
                .redirectInput(ProcessBuilder.Redirect.from(File("/dev/null")))
                .start()
            var err = ""
            val errReader = thread { err = process.errorStream.bufferedReader().readText() }
            val out = process.inputStream.bufferedReader().readText()
            val code = process.waitFor()
            errReader.join()
            result.putInt("code", code)
            result.putString("out", out.trimEnd('\n'))
            result.putString("err", err.trimEnd('\n'))
        } catch (e: Exception) {
            result.putInt("code", -1)
            result.putString("out", "")
            result.putString("err", e.toString())
        }
        return result
    }

    override fun writeFile(path: String, src: ParcelFileDescriptor): Boolean {
        val target = File(path)
        val allowed = target.parentFile?.path == XrayOps.DIR && !target.name.startsWith(".") &&
            target.name.isNotEmpty() && !path.contains("..")
        if (!allowed) {
            src.close()
            return false
        }
        return try {
            ParcelFileDescriptor.AutoCloseInputStream(src).use { input ->
                FileOutputStream(target).use { input.copyTo(it) }
            }
            true
        } catch (_: Exception) {
            false
        }
    }
}
