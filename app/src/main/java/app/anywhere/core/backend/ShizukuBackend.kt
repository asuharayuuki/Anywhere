package app.anywhere.core.backend

import android.content.ComponentName
import android.content.Context
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.IBinder
import android.os.ParcelFileDescriptor
import app.anywhere.BuildConfig
import app.anywhere.IPrivilegedService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import rikka.shizuku.Shizuku
import java.io.File
import kotlin.coroutines.resume

/**
 * Binds a Shizuku user service for each operation and removes it afterwards.
 *
 * `daemon(false)`: Shizuku stops the service when the app process dies (the default, true,
 * would keep it running). Xray is started with setsid, so it is not part of the service's
 * process group and keeps running when the service goes away.
 *
 * Each session has its own tag. Shizuku keeps one service and one client-side connection per
 * tag, so with a shared one, closing a session would also cut off the next.
 */
object ShizukuBackend {
    const val PERMISSION_REQUEST = 2080

    suspend fun awaitBinder(timeoutMs: Long = 3000): Boolean {
        if (Shizuku.pingBinder()) return true
        return withTimeoutOrNull(timeoutMs) {
            suspendCancellableCoroutine { cont ->
                val listener = object : Shizuku.OnBinderReceivedListener {
                    override fun onBinderReceived() {
                        Shizuku.removeBinderReceivedListener(this)
                        if (cont.isActive) cont.resume(true)
                    }
                }
                Shizuku.addBinderReceivedListenerSticky(listener)
                cont.invokeOnCancellation { Shizuku.removeBinderReceivedListener(listener) }
            }
        } ?: false
    }

    /** Null when Shizuku is running and has granted the app. */
    suspend fun problem(): DenyReason? {
        if (!awaitBinder()) return DenyReason.SHIZUKU_NOT_RUNNING
        return try {
            when {
                Shizuku.isPreV11() -> DenyReason.SHIZUKU_TOO_OLD
                Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED -> DenyReason.SHIZUKU_NOT_GRANTED
                else -> null
            }
        } catch (_: Exception) {
            DenyReason.SHIZUKU_NOT_RUNNING
        }
    }

    fun requestPermission(): Boolean = try {
        if (Shizuku.pingBinder() && !Shizuku.isPreV11()) {
            Shizuku.requestPermission(PERMISSION_REQUEST)
            true
        } else {
            false
        }
    } catch (_: Exception) {
        false
    }

    suspend fun open(context: Context): OpenResult = withContext(Dispatchers.Main) {
        problem()?.let { return@withContext OpenResult.Denied(it) }

        val args = Shizuku.UserServiceArgs(
            ComponentName(context.packageName, PrivilegedService::class.java.name),
        )
            .daemon(false)
            .processNameSuffix("priv")
            .tag("priv-${System.nanoTime()}")
            .debuggable(BuildConfig.DEBUG)
            .version(BuildConfig.VERSION_CODE)

        var connection: ServiceConnection? = null
        val binder = withTimeoutOrNull(10_000) {
            suspendCancellableCoroutine<IBinder?> { cont ->
                val conn = object : ServiceConnection {
                    override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
                        if (service != null && service.pingBinder() && cont.isActive) cont.resume(service)
                    }

                    override fun onServiceDisconnected(name: ComponentName?) = Unit
                }
                connection = conn
                try {
                    Shizuku.bindUserService(args, conn)
                } catch (_: Exception) {
                    if (cont.isActive) cont.resume(null)
                }
            }
        }
        val conn = connection
        if (binder == null || conn == null) {
            conn?.let { runCatching { Shizuku.unbindUserService(args, it, true) } }
            return@withContext OpenResult.Denied(DenyReason.SHIZUKU_BIND_FAILED)
        }
        OpenResult.Ok(ShizukuSession(IPrivilegedService.Stub.asInterface(binder), args, conn))
    }
}

private class ShizukuSession(
    private val service: IPrivilegedService,
    private val args: Shizuku.UserServiceArgs,
    private val connection: ServiceConnection,
) : PrivilegedSession {
    override fun exec(script: String): ExecResult = try {
        val b = service.exec(script)
        ExecResult(b.getInt("code", -1), b.getString("out").orEmpty(), b.getString("err").orEmpty())
    } catch (e: Exception) {
        ExecResult(-1, "", e.toString())
    }

    override fun put(src: File, remotePath: String): Boolean = try {
        ParcelFileDescriptor.open(src, ParcelFileDescriptor.MODE_READ_ONLY).use {
            service.writeFile(remotePath, it)
        }
    } catch (_: Exception) {
        false
    }

    override fun close() {
        // remove = true destroys the service process now instead of leaving it cached.
        runCatching { Shizuku.unbindUserService(args, connection, true) }
    }
}
