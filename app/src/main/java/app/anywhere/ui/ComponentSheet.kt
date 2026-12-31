package app.anywhere.ui

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.SheetValue
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import app.anywhere.R
import app.anywhere.core.Msg
import app.anywhere.core.Prefs
import app.anywhere.core.update.Component
import app.anywhere.core.update.UrlCheck
import app.anywhere.core.update.UrlKind
import app.anywhere.core.update.UrlValidator
import app.anywhere.core.update.Updates
import kotlinx.coroutines.launch

/** The three URLs of one component, a check of each on save, and import from a file. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ComponentSheet(c: Component, onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    val urls = remember { mutableStateOf(UrlKind.entries.associateWith { Prefs.url(c, it) }) }
    var results by remember { mutableStateOf<Map<UrlKind, UrlCheck>>(emptyMap()) }
    var validating by remember { mutableStateOf(false) }
    var importUri by remember { mutableStateOf<Uri?>(null) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) importUri = uri
    }

    fun edit(kind: UrlKind, value: String) {
        urls.value = urls.value + (kind to value)
        results = results - kind
    }

    val sheetState = rememberBottomSheetState(
        initialValue = SheetValue.Hidden,
        enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
    )
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp)
                .navigationBarsPadding()
                .imePadding(),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(c.displayName, style = MaterialTheme.typography.headlineSmallEmphasized)
            for (kind in UrlKind.entries) {
                val label = when (kind) {
                    UrlKind.CHECK -> stringResource(R.string.url_check)
                    UrlKind.DOWNLOAD -> stringResource(R.string.url_download)
                    UrlKind.CHECKSUM -> stringResource(R.string.url_checksum, c.checksumFormat.suffix)
                }
                UrlField(label, urls.value.getValue(kind), results[kind]) { edit(kind, it) }
            }
            Text(
                stringResource(R.string.url_placeholders),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (validating) LinearWavyProgressIndicator(Modifier.fillMaxWidth())
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = { picker.launch(arrayOf("*/*")) }, shapes = ButtonDefaults.shapes()) { Text(stringResource(R.string.import_file)) }
                Spacer(Modifier.weight(1f))
                TextButton(shapes = ButtonDefaults.shapes(), onClick = {
                    urls.value = UrlKind.entries.associateWith { c.defaultUrl(it) }
                    results = emptyMap()
                }) { Text(stringResource(R.string.reset_default)) }
                Button(
                    shapes = ButtonDefaults.shapes(),
                    enabled = !validating,
                    onClick = {
                        val u = urls.value
                        if (u.getValue(UrlKind.DOWNLOAD).isBlank()) {
                            results = mapOf(UrlKind.DOWNLOAD to UrlCheck.Fail(Msg(R.string.url_download_required)))
                            return@Button
                        }
                        UrlKind.entries.forEach { Prefs.setUrl(c, it, u.getValue(it)) }
                        Updates.forgetCheck(c)
                        validating = true
                        scope.launch {
                            results = UrlValidator.validate(
                                c,
                                u.getValue(UrlKind.CHECK).trim(),
                                u.getValue(UrlKind.DOWNLOAD).trim(),
                                u.getValue(UrlKind.CHECKSUM).trim(),
                            )
                            validating = false
                        }
                    },
                ) { Text(stringResource(R.string.save)) }
            }
            Spacer(Modifier.height(16.dp))
        }
    }

    importUri?.let { uri ->
        ImportDialog(
            c = c,
            onDismiss = { importUri = null },
            onImport = { hash ->
                Updates.import(c, uri, hash)
                importUri = null
                onDismiss()
            },
        )
    }
}

@Composable
private fun UrlField(label: String, value: String, result: UrlCheck?, onChange: (String) -> Unit) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(label) },
        singleLine = true,
        isError = result is UrlCheck.Fail,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
        supportingText = result?.let {
            {
                when (it) {
                    is UrlCheck.Ok -> Text("✓" + (it.detail?.let { d -> "  $d" } ?: ""), color = MaterialTheme.colorScheme.primary)
                    is UrlCheck.Skipped -> Text("–  " + msgText(it.msg))
                    is UrlCheck.Fail -> Text("✗  " + msgText(it.msg))
                }
            }
        },
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
private fun ImportDialog(c: Component, onDismiss: () -> Unit, onImport: (String) -> Unit) {
    var hash by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.import_title, c.displayName)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.import_hash_help), style = MaterialTheme.typography.bodyMedium)
                OutlinedTextField(
                    value = hash,
                    onValueChange = { hash = it },
                    label = { Text(stringResource(R.string.import_hash_hint)) },
                    minLines = 2,
                    maxLines = 5,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = { TextButton(onClick = { onImport(hash) }) { Text(stringResource(R.string.action_import)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}
