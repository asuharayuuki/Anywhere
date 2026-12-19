package app.anywhere.boot

import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import app.anywhere.core.proxy.SystemProxy

/**
 * Clears http_proxy at boot with WRITE_SECURE_SETTINGS. Touches nothing else: not Xray,
 * not the tile. Runs before the first unlock too.
 */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            Intent.ACTION_LOCKED_BOOT_COMPLETED, Intent.ACTION_BOOT_COMPLETED ->
                SystemProxy.clearWithSecureSettings(context)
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
}
