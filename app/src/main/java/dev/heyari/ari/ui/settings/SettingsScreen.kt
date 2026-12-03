package dev.heyari.ari.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.Hearing
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.RecordVoiceOver
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Devices
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.heyari.ari.R
import dev.heyari.ari.ui.settings.components.SettingsCategoryRow
import dev.heyari.ari.ui.settings.components.SettingsScaffold

@Composable
fun SettingsScreen(
    onBack: () -> Unit,
    onOpenGeneral: () -> Unit,
    onOpenPermissions: () -> Unit,
    onOpenDevices: () -> Unit,
    onOpenWakeWord: () -> Unit,
    onOpenListening: () -> Unit,
    onOpenStt: () -> Unit,
    onOpenTts: () -> Unit,
    onOpenConversation: () -> Unit,
    onOpenLlm: () -> Unit,
    onOpenAutoUpdate: () -> Unit,
    onOpenDeveloper: () -> Unit,
    onOpenDebug: () -> Unit,
) {
    SettingsScaffold(
        title = stringResource(R.string.settings_title),
        onBack = onBack,
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // App Settings
            Text(
                text = stringResource(R.string.settings_section_app),
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            SettingsCategoryRow(
                icon = Icons.Default.Settings,
                title = stringResource(R.string.settings_category_general),
                onClick = onOpenGeneral,
            )
            SettingsCategoryRow(
                icon = Icons.Default.Shield,
                title = stringResource(R.string.settings_category_permissions),
                onClick = onOpenPermissions,
            )
            SettingsCategoryRow(
                icon = Icons.Default.Devices,
                title = stringResource(R.string.settings_category_devices),
                onClick = onOpenDevices,
            )

            Spacer(Modifier.height(8.dp))

            // Listening & Speech
            Text(
                text = stringResource(R.string.settings_section_listening),
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            SettingsCategoryRow(
                icon = Icons.Default.Mic,
                title = stringResource(R.string.settings_category_wakeword),
                onClick = onOpenWakeWord,
            )
            SettingsCategoryRow(
                icon = Icons.Default.Hearing,
                title = stringResource(R.string.settings_category_listening),
                onClick = onOpenListening,
            )
            SettingsCategoryRow(
                icon = Icons.Default.RecordVoiceOver,
                title = stringResource(R.string.settings_category_tts),
                onClick = onOpenTts,
            )
            SettingsCategoryRow(
                icon = Icons.AutoMirrored.Filled.Chat,
                title = stringResource(R.string.settings_category_conversation),
                onClick = onOpenConversation,
            )

            Spacer(Modifier.height(8.dp))

            // AI
            Text(
                text = stringResource(R.string.settings_section_ai),
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            SettingsCategoryRow(
                icon = Icons.AutoMirrored.Filled.Chat,
                title = stringResource(R.string.settings_category_stt),
                onClick = onOpenStt,
            )
            SettingsCategoryRow(
                icon = Icons.Default.AutoAwesome,
                title = stringResource(R.string.settings_category_assistant),
                onClick = onOpenLlm,
            )
            SettingsCategoryRow(
                icon = Icons.Default.CloudDownload,
                title = stringResource(R.string.settings_category_auto_update),
                onClick = onOpenAutoUpdate,
            )

            Spacer(Modifier.height(8.dp))

            // Debug
            Text(
                text = stringResource(R.string.settings_section_debug),
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            SettingsCategoryRow(
                icon = Icons.Default.Code,
                title = stringResource(R.string.settings_category_developer),
                onClick = onOpenDeveloper,
            )
            SettingsCategoryRow(
                icon = Icons.Default.BugReport,
                title = stringResource(R.string.settings_category_debug),
                onClick = onOpenDebug,
            )
        }
    }
}
