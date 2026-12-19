package app.anywhere

import android.annotation.SuppressLint
import android.app.Application
import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

class AnywhereApp : Application() {
    override fun onCreate() {
        super.onCreate()
        // Also runs before the first unlock (BootReceiver is direct-boot aware):
        // nothing here may touch credential-encrypted storage.
        App.context = applicationContext
    }
}

object App {
    /** The application context, which lives as long as the process: not a leak. */
    @SuppressLint("StaticFieldLeak")
    lateinit var context: Context
        internal set

    /** Work that outlives a screen or a tile click. Dies with the process. */
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
}
