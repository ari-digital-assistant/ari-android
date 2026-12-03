package dev.heyari.ari.ui.settings.pages

import android.Manifest
import android.content.pm.PackageManager
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Computer
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.heyari.ari.R
import dev.heyari.ari.devices.QrScanner
import dev.heyari.ari.ui.settings.DevicesViewModel
import dev.heyari.ari.ui.settings.Pairing
import dev.heyari.ari.ui.settings.components.SettingsScaffold
import uniffi.ari_ffi.FfiDeviceKind
import uniffi.ari_ffi.FfiPairedDevice

/** This phone's name, the devices paired with it, and the way to pair more. */
@Composable
fun DevicesSettingsPage(
    onBack: () -> Unit,
    onPair: () -> Unit,
    viewModel: DevicesViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val removalFailed by viewModel.removalFailed.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var removing by remember { mutableStateOf<FfiPairedDevice?>(null) }
    // Resolved here, as LocalContext reads don't follow a language change.
    val couldNotRemove = removalFailed?.let { stringResource(R.string.devices_remove_failed, it) }

    LaunchedEffect(couldNotRemove) {
        couldNotRemove ?: return@LaunchedEffect
        Toast.makeText(context, couldNotRemove, Toast.LENGTH_LONG).show()
        viewModel.consumeRemovalFailed()
    }

    SettingsScaffold(
        title = stringResource(R.string.settings_category_devices),
        onBack = onBack,
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            if (!state.ready) {
                CircularProgressIndicator()
                return@Column
            }
            var name by rememberSaveable(state.name) { mutableStateOf(state.name) }
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text(stringResource(R.string.devices_this_phone_name)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                trailingIcon = {
                    if (name.trim() != state.name && name.isNotBlank()) {
                        TextButton(onClick = { viewModel.rename(name) }) {
                            Text(stringResource(R.string.devices_name_save))
                        }
                    }
                },
            )

            Text(
                text = stringResource(R.string.devices_paired_heading),
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = stringResource(R.string.devices_paired_blurb),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (state.paired.isEmpty()) {
                Text(
                    text = stringResource(R.string.devices_none),
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            state.paired.forEach { device ->
                PairedDeviceRow(device = device, onRemove = { removing = device })
            }

            Button(onClick = onPair, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.devices_pair_computer))
            }
        }
    }

    removing?.let { device ->
        AlertDialog(
            onDismissRequest = { removing = null },
            title = { Text(stringResource(R.string.devices_remove_title, device.name)) },
            text = { Text(stringResource(R.string.devices_remove_body)) },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.remove(device)
                    removing = null
                }) { Text(stringResource(R.string.devices_remove)) }
            },
            dismissButton = {
                TextButton(onClick = { removing = null }) {
                    Text(stringResource(R.string.devices_remove_cancel))
                }
            },
        )
    }
}

@Composable
private fun PairedDeviceRow(device: FfiPairedDevice, onRemove: () -> Unit) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.padding(start = 16.dp, top = 8.dp, bottom = 8.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            val (icon, kind) = when (device.kind) {
                FfiDeviceKind.PHONE -> Icons.Default.PhoneAndroid to R.string.devices_kind_phone
                FfiDeviceKind.COMPUTER -> Icons.Default.Computer to R.string.devices_kind_computer
            }
            Icon(icon, contentDescription = null)
            Column(modifier = Modifier.weight(1f)) {
                Text(device.name, style = MaterialTheme.typography.bodyLarge)
                Text(
                    stringResource(kind),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            IconButton(onClick = onRemove) {
                Icon(Icons.Default.Delete, contentDescription = stringResource(R.string.devices_remove))
            }
        }
    }
}

/**
 * Pair with a computer: scan the QR code its Preferences show, or type the
 * short code instead.
 */
@Composable
fun PairDevicePage(
    onBack: () -> Unit,
    viewModel: DevicesViewModel = hiltViewModel(),
) {
    val pairing by viewModel.pairing.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var camera by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED,
        )
    }
    var asked by rememberSaveable { mutableStateOf(false) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        camera = it
        asked = true
    }
    LaunchedEffect(Unit) {
        if (!camera && !asked) ask.launch(Manifest.permission.CAMERA)
    }

    SettingsScaffold(
        title = stringResource(R.string.devices_pair_computer),
        onBack = onBack,
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            when (val now = pairing) {
                is Pairing.Paired -> {
                    Text(
                        stringResource(R.string.devices_paired, now.name),
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Button(onClick = onBack, modifier = Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.devices_done))
                    }
                    return@Column
                }
                Pairing.Working -> Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    CircularProgressIndicator()
                    Text(stringResource(R.string.devices_pairing))
                }
                is Pairing.Failed -> {
                    Text(
                        stringResource(now.message),
                        color = MaterialTheme.colorScheme.error,
                    )
                    OutlinedButton(onClick = viewModel::again) {
                        Text(stringResource(R.string.devices_try_again))
                    }
                }
                Pairing.Idle -> {}
            }

            Text(stringResource(R.string.devices_scan_instructions))
            if (camera) {
                QrScanner(
                    onScanned = viewModel::scanned,
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(1f),
                )
            } else {
                Text(
                    stringResource(R.string.devices_scan_camera_denied),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            var code by rememberSaveable { mutableStateOf("") }
            OutlinedTextField(
                value = code,
                onValueChange = { typed -> code = typed.filter { it.isDigit() || it == ' ' }.take(9) },
                label = { Text(stringResource(R.string.devices_type_code_label)) },
                supportingText = { Text(stringResource(R.string.devices_type_code_hint)) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedButton(
                onClick = { viewModel.typed(code) },
                enabled = code.isNotBlank() && pairing != Pairing.Working,
            ) { Text(stringResource(R.string.devices_pair_button)) }
        }
    }
}
