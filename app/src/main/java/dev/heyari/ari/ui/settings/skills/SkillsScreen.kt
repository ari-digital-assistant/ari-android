package dev.heyari.ari.ui.settings.skills

import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.SecondaryTabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.heyari.ari.R
import dev.heyari.ari.ui.components.AriTopBar
import java.time.Duration
import java.time.Instant
import uniffi.ari_ffi.FfiBrowseEntry

/**
 * SavedStateHandle key the [SkillDetailScreen] sets when an install
 * happens during a browse-source visit. The Skills screen reads this
 * one-shot signal on resume and switches to the Installed tab so the
 * user lands on the row for the skill they just installed instead of
 * being thrown back to the Browse list they came from.
 */
const val SKILLS_SHOW_INSTALLED_TAB_KEY = "skills_show_installed_tab"

@Composable
fun SkillsScreen(
    onBack: () -> Unit,
    onOpenDetail: (id: String, source: String) -> Unit,
    initialTypeFilter: String? = null,
    /**
     * Hook into the parent NavBackStackEntry's SavedStateHandle so the
     * screen can pick up a "switch to Installed tab" signal that
     * [SkillDetailScreen] dropped there after a browse-source install.
     * Returns true once and only once; subsequent calls return false so
     * recompositions don't replay the jump.
     */
    consumeShowInstalledTabFlag: () -> Boolean = { false },
    viewModel: SkillsViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var selectedTab by rememberSaveable { mutableIntStateOf(if (initialTypeFilter != null) 1 else 0) }
    var typeFilter by rememberSaveable { mutableStateOf(initialTypeFilter) }

    // Auto-refresh each tab when it becomes visible, per wtf.md. The update
    // check is quiet: offline, an error card for a check nobody asked for is
    // noise, and the refresh button still reports one. Browse keeps its error,
    // since without it an empty list would look like no skills.
    LaunchedEffect(selectedTab) {
        when (selectedTab) {
            0 -> viewModel.checkForUpdates(quiet = true)
            1 -> viewModel.browse()
        }
    }

    // Re-pull the installed list whenever this screen returns to the
    // foreground. SkillsScreen and SkillDetailScreen are sibling
    // composables in the NavHost, so each holds its own ViewModel
    // instance — installs that happen on the detail screen don't
    // automatically appear in this screen's `state.installed` list. A
    // cheap full re-list on resume keeps the two views in sync without
    // having to re-architect the VM scope, and it's just an in-memory
    // store walk plus a sort, so the cost is negligible.
    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    androidx.compose.runtime.DisposableEffect(lifecycleOwner) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) {
                viewModel.refresh()
                if (consumeShowInstalledTabFlag()) {
                    selectedTab = 0
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    Scaffold(
        // See SettingsScaffold: edge-to-edge means the window never resizes
        // for the keyboard, so the scaffold has to.
        modifier = Modifier.imePadding(),
        topBar = {
            AriTopBar(
                title = stringResource(R.string.skills_title),
                onBack = onBack,
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            SecondaryTabRow(selectedTabIndex = selectedTab) {
                Tab(
                    selected = selectedTab == 0,
                    onClick = { selectedTab = 0 },
                    text = { Text(stringResource(R.string.skills_tab_installed)) },
                )
                Tab(
                    selected = selectedTab == 1,
                    onClick = { selectedTab = 1 },
                    text = { Text(stringResource(R.string.skills_tab_browse)) },
                )
            }

            when (selectedTab) {
                0 -> InstalledTab(state, viewModel, onOpenDetail)
                else -> BrowseTab(state, viewModel, onOpenDetail, typeFilter, onClearTypeFilter = { typeFilter = null })
            }
        }
    }
}

@Composable
private fun InstalledTab(
    state: SkillsScreenState,
    viewModel: SkillsViewModel,
    onOpenDetail: (id: String, source: String) -> Unit,
) {
    var pendingUninstall by remember { mutableStateOf<String?>(null) }

    pendingUninstall?.let { id ->
        AlertDialog(
            onDismissRequest = { pendingUninstall = null },
            title = { Text(stringResource(R.string.skills_uninstall_confirm_title)) },
            text = {
                val name = state.installedDisplays[id]?.name ?: id
                Text(stringResource(R.string.skills_uninstall_confirm_message, name))
            },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.uninstall(id)
                    pendingUninstall = null
                }) {
                    Text(stringResource(R.string.skills_uninstall_confirm_ok))
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingUninstall = null }) {
                    Text(stringResource(R.string.skills_uninstall_confirm_cancel))
                }
            },
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = lastCheckedLabel(state.lastCheckedInstalled),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
            IconButton(onClick = viewModel::checkForUpdates, enabled = !state.checking) {
                if (state.checking) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(20.dp),
                        strokeWidth = 2.dp,
                    )
                } else {
                    Icon(Icons.Default.Refresh, contentDescription = stringResource(R.string.skills_refresh))
                }
            }
        }

        state.errorMessage?.let { ErrorCard(it) }

        if (state.updates.isNotEmpty()) {
            UpdatesBanner(
                updates = state.updates,
                installingIds = state.installingIds,
                onInstall = viewModel::installUpdate,
            )
        }

        if (state.installed.isEmpty()) {
            Text(
                text = stringResource(R.string.skills_empty_installed),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            val updatableIds = remember(state.updates) { state.updates.map { it.id }.toSet() }
            for (skill in state.installed) {
                val display = state.installedDisplays[skill.id]
                InstalledRow(
                    name = display?.name?.ifBlank { null } ?: skill.id,
                    description = display?.description.orEmpty(),
                    version = skill.version,
                    updateAvailable = skill.id in updatableIds,
                    onClick = { onOpenDetail(skill.id, "installed") },
                    onUninstall = { pendingUninstall = skill.id },
                    busy = skill.id in state.installingIds,
                )
            }
        }
    }
}

@Composable
private fun InstalledRow(
    name: String,
    description: String,
    version: String,
    updateAvailable: Boolean,
    onClick: () -> Unit,
    onUninstall: () -> Unit,
    busy: Boolean,
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant,
        ),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = name,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                )
                if (description.isNotBlank()) {
                    Text(
                        text = description,
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = stringResource(R.string.skills_detail_version, version),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (updateAvailable) {
                        Spacer(Modifier.size(8.dp))
                        UpdateAvailablePill()
                    }
                }
            }
            if (busy) {
                CircularProgressIndicator(
                    modifier = Modifier.size(20.dp),
                    strokeWidth = 2.dp,
                )
            } else {
                IconButton(onClick = onUninstall) {
                    Icon(
                        Icons.Default.Delete,
                        contentDescription = stringResource(R.string.skills_uninstall),
                        tint = MaterialTheme.colorScheme.error,
                    )
                }
            }
        }
    }
}

@Composable
private fun UpdateAvailablePill() {
    Surface(
        shape = MaterialTheme.shapes.small,
        color = MaterialTheme.colorScheme.tertiaryContainer,
    ) {
        Text(
            text = stringResource(R.string.skills_update_available_pill),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onTertiaryContainer,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
        )
    }
}

@Composable
private fun UpdatesBanner(
    updates: List<uniffi.ari_ffi.FfiSkillUpdate>,
    installingIds: Set<String>,
    onInstall: (String) -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.tertiaryContainer,
        ),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = if (updates.size == 1) {
                    stringResource(R.string.update_banner_skill_one)
                } else {
                    stringResource(R.string.update_banner_skill_many, updates.size)
                },
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onTertiaryContainer,
            )
            for (update in updates) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = update.displayName.ifBlank { update.id },
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onTertiaryContainer,
                        )
                        Text(
                            text = "${update.installedVersion} → ${update.availableVersion}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onTertiaryContainer,
                        )
                    }
                    val installing = update.id in installingIds
                    Button(onClick = { onInstall(update.id) }, enabled = !installing) {
                        if (installing) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.onPrimary,
                            )
                        } else {
                            Text(stringResource(R.string.skills_install))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun BrowseTab(
    state: SkillsScreenState,
    viewModel: SkillsViewModel,
    onOpenDetail: (id: String, source: String) -> Unit,
    typeFilter: String? = null,
    onClearTypeFilter: () -> Unit = {},
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = lastCheckedLabel(state.lastCheckedBrowse),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
            IconButton(onClick = viewModel::browse, enabled = !state.browsing) {
                if (state.browsing) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(20.dp),
                        strokeWidth = 2.dp,
                    )
                } else {
                    Icon(Icons.Default.Refresh, contentDescription = stringResource(R.string.skills_refresh))
                }
            }
        }

        if (typeFilter != null) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.secondaryContainer,
                    ),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = typeFilter.replaceFirstChar { it.uppercase() } + "s",
                            style = MaterialTheme.typography.labelMedium,
                        )
                        IconButton(
                            onClick = onClearTypeFilter,
                            modifier = Modifier.size(20.dp),
                        ) {
                            Icon(Icons.Default.Delete, contentDescription = stringResource(R.string.skills_clear_filter_description), modifier = Modifier.size(16.dp))
                        }
                    }
                }
            }
        }

        OutlinedTextField(
            value = state.browseQuery,
            onValueChange = viewModel::setBrowseQuery,
            modifier = Modifier.fillMaxWidth(),
            placeholder = { Text(stringResource(R.string.skills_search_hint)) },
            leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
            singleLine = true,
        )

        FilterChip(
            selected = state.hideInstalledInBrowse,
            onClick = { viewModel.setHideInstalledInBrowse(!state.hideInstalledInBrowse) },
            label = { Text(stringResource(R.string.skills_browse_hide_installed)) },
        )

        state.errorMessage?.let { ErrorCard(it) }

        val matches = remember(state.browse, state.browseQuery, typeFilter) {
            browseMatches(state.browse, typeFilter, state.browseQuery)
        }
        val filtered = remember(matches, state.hideInstalledInBrowse) {
            if (state.hideInstalledInBrowse) matches.filterNot { it.installed } else matches
        }

        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            when {
                state.browsing && state.browse.isEmpty() -> {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.Center,
                    ) {
                        CircularProgressIndicator()
                    }
                }
                filtered.isEmpty() -> {
                    // Everything that matched is hidden: "no skills match" would
                    // send the user hunting for a typo that isn't there.
                    val allInstalled = matches.isNotEmpty()
                    Text(
                        text = stringResource(
                            if (allInstalled) R.string.skills_empty_browse_all_installed
                            else R.string.skills_empty_browse,
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                else -> {
                    for (entry in filtered) {
                        BrowseRow(
                            entry = entry,
                            activeLocale = state.activeLocale,
                            onClick = { onOpenDetail(entry.id, "browse") },
                        )
                    }
                }
            }
        }
    }
}

/**
 * The registry entries that pass the type chip and the search box, which
 * matches a skill's name or id. "Hide installed" applies on top, separately,
 * so the empty state can tell "nothing matches" from "it's all installed".
 */
internal fun browseMatches(
    entries: List<FfiBrowseEntry>,
    typeFilter: String?,
    query: String,
): List<FfiBrowseEntry> = entries.filter { entry ->
    (typeFilter == null || entry.skillType.equals(typeFilter, ignoreCase = true)) &&
        (query.isBlank() ||
            entry.name.contains(query, ignoreCase = true) ||
            entry.displayName.contains(query, ignoreCase = true) ||
            entry.id.contains(query, ignoreCase = true))
}

@Composable
private fun BrowseRow(
    entry: uniffi.ari_ffi.FfiBrowseEntry,
    activeLocale: String,
    onClick: () -> Unit,
) {
    val supportsActive = entry.languages.any { it.equals(activeLocale, ignoreCase = true) }
    // Pull the per-locale display strings if the registry index has
    // them for the user's active locale; fall back to the canonical
    // English `name` + `description` otherwise. Phase 11 added the
    // `localizations` map to FfiBrowseEntry so older registry entries
    // (and English itself) just resolve to the canonical fields.
    val localized = if (activeLocale != "en") {
        entry.localizations[activeLocale]
            ?: entry.localizations.entries.firstOrNull { it.key.equals(activeLocale, ignoreCase = true) }?.value
    } else null
    val displayName = (localized?.displayName ?: entry.displayName).ifBlank { entry.id }
    val displayDescription = localized?.description ?: entry.description
    val showsEnglishFallback = activeLocale != "en" && localized == null && entry.description.isNotBlank()
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .let { mod ->
                // Accent border for skills that support the user's current
                // language. Cheap visual cue that doesn't filter the list —
                // language-mismatched skills are still installable, just
                // gated by a confirmation dialog on the detail screen.
                if (supportsActive) {
                    mod.then(
                        Modifier.border(
                            width = 2.dp,
                            color = MaterialTheme.colorScheme.primary,
                            shape = MaterialTheme.shapes.medium,
                        )
                    )
                } else mod
            }
            .clickable(onClick = onClick),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant,
        ),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = displayName,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = "v${entry.version}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (displayDescription.isNotBlank()) {
                Text(
                    text = displayDescription,
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 2,
                )
            }
            if (showsEnglishFallback) {
                // Subtle tag flagging that the row is rendering the
                // canonical English copy because the skill author hasn't
                // shipped a translation for the user's locale yet. Helps
                // users understand why their Italian-set Ari is showing
                // English text on a Browse row.
                Text(
                    text = stringResource(R.string.skills_browse_in_english_fallback),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.outline,
                )
            }
            if (entry.languages.isNotEmpty()) {
                Spacer(Modifier.size(4.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    for (code in entry.languages) {
                        LanguageChip(code = code, highlight = code.equals(activeLocale, ignoreCase = true))
                    }
                }
            }
            if (entry.installed) {
                Spacer(Modifier.size(4.dp))
                Text(
                    text = stringResource(R.string.skills_detail_installed_badge),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        }
    }
}

@Composable
private fun LanguageChip(code: String, highlight: Boolean) {
    Surface(
        shape = MaterialTheme.shapes.small,
        color = if (highlight) MaterialTheme.colorScheme.primaryContainer
        else MaterialTheme.colorScheme.tertiaryContainer,
    ) {
        Text(
            text = code.uppercase(),
            style = MaterialTheme.typography.labelSmall,
            color = if (highlight) MaterialTheme.colorScheme.onPrimaryContainer
            else MaterialTheme.colorScheme.onTertiaryContainer,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
        )
    }
}

/**
 * Resolve a [SkillErrorMessage] to a localised string against the active
 * locale. Lives in the Composable layer (not the ViewModel) so the language
 * follows the UI's configuration. Shared with [SkillDetailScreen].
 */
@Composable
internal fun skillErrorText(error: SkillErrorMessage): String =
    if (error.arg != null) stringResource(error.resId, error.arg)
    else stringResource(error.resId)

@Composable
private fun ErrorCard(error: SkillErrorMessage) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.errorContainer,
        ),
    ) {
        Box(modifier = Modifier.padding(16.dp)) {
            Text(
                text = skillErrorText(error),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onErrorContainer,
            )
        }
    }
}

@Composable
private fun lastCheckedLabel(instant: Instant?): String {
    if (instant == null) return stringResource(R.string.skills_last_checked_never)
    val elapsed = Duration.between(instant, Instant.now())
    val minutes = elapsed.toMinutes()
    return when {
        minutes < 1 -> stringResource(R.string.skills_last_checked_just_now)
        minutes < 60 -> stringResource(R.string.skills_last_checked_minutes, minutes.toInt())
        elapsed.toHours() < 24 -> stringResource(R.string.skills_last_checked_hours, elapsed.toHours().toInt())
        else -> stringResource(R.string.skills_last_checked_days, elapsed.toDays().toInt())
    }
}
