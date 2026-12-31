package app.anywhere.ui

import android.database.ContentObserver
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import app.anywhere.App
import app.anywhere.core.proxy.SystemProxy
import app.anywhere.core.state.Controller
import app.anywhere.ui.theme.AnywhereTheme
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private val editor: EditorState by viewModels()

    private val proxyObserver = object : ContentObserver(Handler(Looper.getMainLooper())) {
        override fun onChange(selfChange: Boolean) = Controller.onProxyChanged()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent {
            AnywhereTheme { AppRoot(editor) }
        }
    }

    override fun onStart() {
        super.onStart()
        contentResolver.registerContentObserver(Settings.Global.getUriFor(SystemProxy.KEY), false, proxyObserver)
        // Opening the main screen is one of the three times the tile is updated.
        App.scope.launch { Controller.refresh(pushTile = true) }
    }

    override fun onStop() {
        contentResolver.unregisterContentObserver(proxyObserver)
        super.onStop()
    }

    override fun onDestroy() {
        super.onDestroy()
        // The screen was destroyed (not recreated for a configuration change): the app exits.
        // Staying in the recents list without being destroyed is not an exit.
        // No privileged process is open between operations; Xray keeps running on its own.
        if (!isChangingConfigurations) Process.killProcess(Process.myPid())
    }
}
