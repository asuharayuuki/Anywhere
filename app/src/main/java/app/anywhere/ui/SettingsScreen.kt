package app.anywhere.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.ListItemShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.ToggleButtonDefaults
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.anywhere.BuildConfig
import app.anywhere.R
import app.anywhere.boot.BootReset
import app.anywhere.core.Msg
import app.anywhere.core.Prefs
import app.anywhere.core.Sessions
import app.anywhere.core.backend.BackendType
import app.anywhere.core.backend.DenyReason
import app.anywhere.core.proxy.SystemProxy
import app.anywhere.core.state.Controller
import app.anywhere.core.state.Status
import app.anywhere.core.state.xrayRunning
import app.anywhere.core.update.CheckState
import app.anywhere.core.update.Component
import app.anywhere.core.update.ComponentRow
import app.anywhere.core.update.Updates
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    snackbar: SnackbarHostState,
    openSheet: Component?,
    onSheetChange: (Component?) -> Unit,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val status by Controller.status.collectAsStateWithLifecycle()
    val rows by Updates.rows.collectAsStateWithLifecycle()
    var backend by remember { mutableStateOf(Prefs.backend) }
    var viaProxy by remember { mutableStateOf(Prefs.downloadViaProxy) }
    var bootReset by remember { mutableStateOf(BootReset.isEnabled(context)) }
    var secureSettings by remember { mutableStateOf(SystemProxy.hasSecureSettings(context)) }
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()

    LaunchedEffect(Unit) { Updates.loadInstalled() }

    val backendLocked = status.xrayRunning || status == Status.Busy

    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        containerColor = screenBackground,
        topBar = {
            LargeFlexibleTopAppBar(
                title = { Text(stringResource(R.string.settings)) },
                navigationIcon = { BackButton(onBack) },
                // Opaque in both states: lerping from Color.Transparent (transparent black)
                // darkened the bar while it collapsed.
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = screenBackground,
                    scrolledContainerColor = screenBackground,
                ),
                scrollBehavior = scrollBehavior,
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        LazyColumn(
            contentPadding = PaddingValues(top = padding.calculateTopPadding()),
            modifier = Modifier.fillMaxWidth(),
        ) {
            item {
                SegmentedGroup(R.string.section_backend) {
                    row { shapes ->
                        SegmentedListItem(
                            shapes = shapes,
                            colors = groupItemColors(),
                            supportingContent = if (backendLocked) {
                                { Text(stringResource(R.string.backend_locked_hint)) }
                            } else {
                                null
                            },
                        ) {
                            BackendToggle(backend, enabled = !backendLocked) { t ->
                                backend = t
                                Prefs.backend = t
                                scope.launch { Controller.refresh(pushTile = false) }
                            }
                        }
                    }
                    row { shapes ->
                        val s = status
                        SegmentedListItem(
                            shapes = shapes,
                            colors = groupItemColors(),
                            trailingContent = if (s is Status.NoPermission && s.reason == DenyReason.SHIZUKU_NOT_GRANTED) {
                                {
                                    TextButton(onClick = { Controller.requestShizukuPermission() }) {
                                        Text(stringResource(R.string.action_request_permission))
                                    }
                                }
                            } else {
                                null
                            },
                        ) { Text(permissionText(s)) }
                    }
                }
            }

            item {
                SegmentedGroup(R.string.section_components) {
                    for (c in Component.entries) {
                        row { shapes ->
                            ComponentListItem(c, rows.getValue(c), status.xrayRunning, shapes, onOpen = { onSheetChange(c) })
                        }
                    }
                    row { shapes ->
                        SegmentedListItem(
                            onClick = { Updates.checkAll() },
                            shapes = shapes,
                            colors = groupItemColors(),
                            leadingContent = { Icon(Icons.Filled.Refresh, contentDescription = null) },
                        ) { Text(stringResource(R.string.check_updates)) }
                    }
                    row { shapes ->
                        SegmentedListItem(
                            checked = viaProxy,
                            onCheckedChange = {
                                viaProxy = it
                                Prefs.downloadViaProxy = it
                            },
                            shapes = shapes,
                            colors = groupItemColors(),
                            trailingContent = { IconSwitch(viaProxy, onCheckedChange = null) },
                        ) { Text(stringResource(R.string.download_via_proxy)) }
                    }
                }
            }

            item {
                SegmentedGroup(R.string.section_boot) {
                    row { shapes ->
                        SegmentedListItem(
                            checked = bootReset,
                            onCheckedChange = {
                                BootReset.setEnabled(context, it)
                                bootReset = it
                            },
                            shapes = shapes,
                            colors = groupItemColors(),
                            supportingContent = if (!secureSettings) {
                                { Text(stringResource(R.string.boot_reset_needs_permission), color = MaterialTheme.colorScheme.error) }
                            } else {
                                null
                            },
                            trailingContent = { IconSwitch(bootReset, onCheckedChange = null) },
                        ) { Text(stringResource(R.string.boot_reset)) }
                    }
                    if (!secureSettings) {
                        row { shapes ->
                            SegmentedListItem(
                                onClick = { scope.launch { secureSettings = Controller.grantSecureSettings() } },
                                shapes = shapes,
                                colors = groupItemColors(),
                            ) {
                                Text(stringResource(R.string.action_grant_secure_settings), color = MaterialTheme.colorScheme.primary)
                            }
                        }
                    }
                }
            }

            item {
                SegmentedGroup(R.string.section_about) {
                    row { shapes ->
                        SegmentedListItem(
                            shapes = shapes,
                            colors = groupItemColors(),
                            supportingContent = { Text(BuildConfig.VERSION_NAME) },
                        ) { Text(stringResource(R.string.version_label)) }
                    }
                }
            }

            item {
                Spacer(Modifier.navigationBarsPadding().height(24.dp))
            }
        }
    }

    openSheet?.let { ComponentSheet(it, onDismiss = { onSheetChange(null) }) }
}

/** Root | Shizuku as a connected button group. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun BackendToggle(selected: BackendType, enabled: Boolean, onSelect: (BackendType) -> Unit) {
    val options = BackendType.entries
    Row(
        Modifier.fillMaxWidth().padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween),
    ) {
        options.forEachIndexed { i, t ->
            ToggleButton(
                checked = selected == t,
                onCheckedChange = { if (it && selected != t) onSelect(t) },
                enabled = enabled,
                shapes = when (i) {
                    0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
                    options.lastIndex -> ButtonGroupDefaults.connectedTrailingButtonShapes()
                    else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
                },
                colors = ToggleButtonDefaults.colors(),
                modifier = Modifier.weight(1f),
            ) {
                // The check keeps the choice visible while the buttons are disabled.
                if (selected == t) {
                    Icon(Icons.Filled.Check, contentDescription = null, modifier = Modifier.size(ToggleButtonDefaults.IconSize))
                    Spacer(Modifier.width(ToggleButtonDefaults.IconSpacing))
                }
                Text(stringResource(if (t == BackendType.ROOT) R.string.backend_root else R.string.backend_shizuku))
            }
        }
    }
}

@Composable
private fun permissionText(status: Status): String = when (status) {
    is Status.Checking -> stringResource(R.string.state_checking)
    is Status.NoPermission -> stringResource(Sessions.denyMessage(status.reason))
    else -> stringResource(R.string.perm_granted)
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ComponentListItem(
    c: Component,
    row: ComponentRow,
    xrayRunning: Boolean,
    shapes: ListItemShapes,
    onOpen: () -> Unit,
) {
    val installed = row.installed
    val installedText = when {
        installed == null -> "—"
        !installed.present -> stringResource(R.string.not_installed)
        else -> installed.label ?: "?"
    }
    val stateText: String? = when (val s = row.state) {
        CheckState.Idle, is CheckState.Working -> null
        CheckState.Checking -> stringResource(R.string.state_checking)
        CheckState.UpToDate -> stringResource(R.string.state_up_to_date)
        is CheckState.Available -> stringResource(R.string.state_available, s.tag)
        is CheckState.Incomparable -> stringResource(R.string.state_incomparable)
        CheckState.NoCheckUrl -> stringResource(R.string.state_no_check_url)
        CheckState.Unreachable -> stringResource(R.string.state_unreachable)
        CheckState.BadResponse -> stringResource(R.string.state_bad_response)
        is CheckState.Failed -> msgText(s.msg)
    }
    val isError = row.state is CheckState.Failed || row.state == CheckState.Unreachable || row.state == CheckState.BadResponse

    SegmentedListItem(
        onClick = onOpen,
        shapes = shapes,
        colors = groupItemColors(),
        supportingContent = {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(installedText)
                if (stateText != null) {
                    Text(
                        stateText,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                    )
                }
                val working = row.state as? CheckState.Working
                if (working != null) {
                    val p = working.progress
                    val m = Modifier.fillMaxWidth().padding(top = 6.dp)
                    if (p != null) LinearWavyProgressIndicator(progress = { p }, modifier = m) else LinearWavyProgressIndicator(m)
                }
            }
        },
        trailingContent = {
            when (val s = row.state) {
                is CheckState.Working -> if (s.cancellable) TextButton(onClick = { Updates.cancel(c) }) { Text(stringResource(R.string.cancel)) }
                CheckState.Checking -> CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
                is CheckState.Available, is CheckState.Incomparable ->
                    TextButton(onClick = { Updates.update(c) }) { Text(stringResource(R.string.action_update)) }
                CheckState.NoCheckUrl ->
                    TextButton(onClick = { Updates.update(c) }) { Text(stringResource(R.string.action_download)) }
                CheckState.Unreachable ->
                    if (xrayRunning) {
                        TextButton(onClick = { Updates.checkOne(c, forceProxy = true) }) { Text(stringResource(R.string.action_retry_proxy)) }
                    } else {
                        TextButton(onClick = onOpen) { Text(stringResource(R.string.import_file)) }
                    }
                else -> if (installed != null && !installed.present && s !is CheckState.Failed) {
                    TextButton(onClick = { Updates.update(c) }) { Text(stringResource(R.string.action_download)) }
                }
            }
        },
        verticalAlignment = Alignment.CenterVertically,
    ) { Text(c.displayName) }
}

@Composable
fun msgText(msg: Msg): String = stringResource(msg.res, *msg.args.toTypedArray())
