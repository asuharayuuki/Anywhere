package app.anywhere.boot

import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.Settings
import app.anywhere.core.proxy.SystemProxy

/**
 * Clears http_proxy at boot with WRITE_SECURE_SETTINGS. Touches nothing else: not Xray,
 * not the tile. Runs before the first unlock too.
 *
 * Since Android 15 both broadcasts also arrive when the app leaves the stopped state (after a
 * force stop), so they do not prove a reboot: see [BootReset.proxySetThisBoot].
 */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            Intent.ACTION_LOCKED_BOOT_COMPLETED, Intent.ACTION_BOOT_COMPLETED ->
                if (!BootReset.proxySetThisBoot(context)) SystemProxy.clearWithSecureSettings(context)
        }
    }
}

/** The settings switch is the receiver's enabled state: nothing to read before unlock. */
object BootReset {
    private fun component(ctx: Context) = ComponentName(ctx, BootReceiver::class.java)

    fun isEnabled(ctx: Context): Boolean = when (ctx.packageManager.getComponentEnabledSetting(component(ctx))) {
        PackageManager.COMPONENT_ENABLED_STATE_DISABLED -> false
        else -> true // DEFAULT means the manifest's android:enabled="true"
    }

    fun setEnabled(ctx: Context, enabled: Boolean) {
        ctx.packageManager.setComponentEnabledSetting(
            component(ctx),
            if (enabled) PackageManager.COMPONENT_ENABLED_STATE_ENABLED else PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
            PackageManager.DONT_KILL_APP,
        )
    }

    /** Device-protected, so that the receiver can read it before the first unlock. */
    private fun prefs(ctx: Context) =
        ctx.createDeviceProtectedStorageContext().getSharedPreferences("boot", Context.MODE_PRIVATE)

    private fun bootCount(ctx: Context) = Settings.Global.getInt(ctx.contentResolver, Settings.Global.BOOT_COUNT, -1)

    /** Remembers that http_proxy was set during the current boot. Written at once: the process may be killed. */
    fun markProxySet(ctx: Context) {
        val count = bootCount(ctx)
        if (prefs(ctx).getInt("proxy_set_boot", -1) != count) prefs(ctx).edit().putInt("proxy_set_boot", count).commit()
    }

    /** False after a reboot, and when the boot count is unknown. */
    fun proxySetThisBoot(ctx: Context): Boolean {
        val count = bootCount(ctx)
        return count != -1 && prefs(ctx).getInt("proxy_set_boot", -1) == count
    }
}
