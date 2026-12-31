package app.anywhere.ui

import androidx.activity.compose.BackHandler
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalResources
import app.anywhere.core.Messages
import app.anywhere.core.update.Component

enum class Screen { HOME, SETTINGS, EDITOR }

@Composable
fun AppRoot(editor: EditorState) {
    var screen by rememberSaveable { mutableStateOf(Screen.HOME) }
    var openSheet by rememberSaveable { mutableStateOf<Component?>(null) }
    val snackbar = remember { SnackbarHostState() }
    // Follows a language change made in the system settings while the app is open.
    val resources by rememberUpdatedState(LocalResources.current)

    LaunchedEffect(Unit) {
        Messages.flow.collect { m ->
            snackbar.showSnackbar(resources.getString(m.res, *m.args.toTypedArray()))
        }
    }

    when (screen) {
        Screen.HOME -> HomeScreen(
            snackbar = snackbar,
            onSettings = { screen = Screen.SETTINGS },
            onEditor = { screen = Screen.EDITOR },
            onInstallXray = {
                openSheet = Component.XRAY
                screen = Screen.SETTINGS
            },
        )
        Screen.SETTINGS -> {
            BackHandler { screen = Screen.HOME }
            SettingsScreen(
                snackbar = snackbar,
                openSheet = openSheet,
                onSheetChange = { openSheet = it },
                onBack = { screen = Screen.HOME },
            )
        }
        Screen.EDITOR -> EditorScreen(
            state = editor,
            snackbar = snackbar,
            onClose = {
                editor.close()
                screen = Screen.HOME
            },
        )
    }
}
