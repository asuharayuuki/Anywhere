package app.anywhere.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.anywhere.R
import app.anywhere.core.backend.BackendType
import app.anywhere.core.backend.DenyReason
import app.anywhere.core.state.Controller
import app.anywhere.core.state.Status
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    snackbar: SnackbarHostState,
    onSettings: () -> Unit,
    onEditor: () -> Unit,
    onInstallXray: () -> Unit,
) {
    val status by Controller.status.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()

    val onPower: () -> Unit = {
        when (val s = status) {
            Status.Disconnected -> scope.launch { Controller.connect() }
            // Errors resolve to the safe side: disconnected.
            Status.Connected, Status.Error01, Status.Error10 -> scope.launch { Controller.disconnect() }
            is Status.NoPermission ->
                if (s.reason == DenyReason.SHIZUKU_NOT_GRANTED) Controller.requestShizukuPermission() else onSettings()
            Status.NotInstalled -> onInstallXray()
            is Status.Checking, Status.Busy -> Unit
        }
    }

    Scaffold(
        containerColor = screenBackground,
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.app_name), style = MaterialTheme.typography.titleLargeEmphasized) },
                actions = {
                    FilledTonalIconButton(onClick = onSettings, modifier = Modifier.padding(end = 8.dp)) {
                        Icon(Icons.Filled.Settings, contentDescription = stringResource(R.string.settings))
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = screenBackground, scrolledContainerColor = screenBackground),
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        Column(
            modifier = Modifier.fillMaxSize().padding(padding),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Spacer(Modifier.weight(1f))
            PowerButton(status, onPower)
            Spacer(Modifier.height(32.dp))
            Text(statusText(status), style = MaterialTheme.typography.headlineMediumEmphasized)
            Spacer(Modifier.weight(1f))
            FilledTonalButton(
                onClick = onEditor,
                shapes = ButtonDefaults.shapes(),
                contentPadding = ButtonDefaults.MediumContentPadding,
                modifier = Modifier.height(ButtonDefaults.MediumContainerHeight),
            ) {
                Icon(Icons.Filled.Edit, contentDescription = null, modifier = Modifier.size(ButtonDefaults.MediumIconSize))
                Spacer(Modifier.width(ButtonDefaults.MediumIconSpacing))
                Text(stringResource(R.string.config_file), style = MaterialTheme.typography.titleMedium)
            }
            Spacer(Modifier.height(48.dp))
        }
    }
}

/** Always a circle. Colors follow the state with the expressive motion scheme; working states show the loading indicator. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun PowerButton(status: Status, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val motion = MaterialTheme.motionScheme
    val working = status == Status.Busy || status is Status.Checking
    val connected = status == Status.Connected
    val error = status == Status.Error01 || status == Status.Error10
    val outlined = status is Status.NoPermission || status == Status.NotInstalled

    val container by animateColorAsState(
        when {
            connected -> colors.primaryContainer
            error -> colors.errorContainer
            outlined -> Color.Transparent
            else -> colors.surfaceContainerHighest
        },
        motion.defaultEffectsSpec(),
        label = "container",
    )
    val content by animateColorAsState(
        when {
            connected -> colors.onPrimaryContainer
            error -> colors.onErrorContainer
            else -> colors.onSurfaceVariant
        },
        motion.defaultEffectsSpec(),
        label = "content",
    )
    val icon = when {
        connected -> R.drawable.ic_cloud
        error -> R.drawable.ic_cloud_alert
        else -> R.drawable.ic_cloud_off
    }

    Surface(
        onClick = onClick,
        enabled = !working,
        shape = CircleShape,
        color = container,
        contentColor = content,
        border = if (outlined) BorderStroke(2.dp, colors.outline) else null,
        modifier = Modifier.size(208.dp),
    ) {
        Box(contentAlignment = Alignment.Center) {
            if (working) {
                LoadingIndicator(Modifier.size(96.dp), color = colors.primary)
            } else {
                Icon(painterResource(icon), contentDescription = statusText(status), modifier = Modifier.size(80.dp))
            }
        }
    }
}

@Composable
fun statusText(status: Status): String = stringResource(
    when (status) {
        is Status.Checking ->
            if (status.backend == BackendType.ROOT) R.string.status_checking_root else R.string.status_checking_shizuku
        Status.Busy -> R.string.status_busy
        Status.Connected -> R.string.status_connected
        Status.Disconnected -> R.string.status_disconnected
        Status.Error01 -> R.string.status_error_01
        Status.Error10 -> R.string.status_error_10
        is Status.NoPermission -> R.string.status_no_permission
        Status.NotInstalled -> R.string.status_not_installed
    },
)
