package dev.heyari.ari.ui.settings.skills

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.heyari.ari.BuildConfig
import dev.heyari.ari.R
import dev.heyari.ari.data.SettingsRepository
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class SkillNoticeViewModel @Inject constructor(
    private val settingsRepository: SettingsRepository,
) : ViewModel() {

    val agreed: StateFlow<Boolean> =
        settingsRepository.skillNoticeAgreed.stateIn(viewModelScope, SharingStarted.Eagerly, false)

    fun agree() {
        viewModelScope.launch { settingsRepository.setSkillNoticeAgreed() }
    }
}

/**
 * Wraps anything that installs skills. F-Droid lets an app download code it
 * hasn't checked only once the user has been told so and agreed, so its build
 * asks before the first one. Every other build goes straight ahead.
 */
@Composable
internal fun rememberSkillNotice(viewModel: SkillNoticeViewModel = hiltViewModel()): (() -> Unit) -> Unit {
    val agreed by viewModel.agreed.collectAsStateWithLifecycle()
    var pending by remember { mutableStateOf<(() -> Unit)?>(null) }
    pending?.let { install ->
        AlertDialog(
            onDismissRequest = { pending = null },
            title = { Text(stringResource(R.string.skills_fdroid_notice_title)) },
            text = { Text(stringResource(R.string.skills_fdroid_notice_message)) },
            confirmButton = {
                TextButton(onClick = {
                    pending = null
                    viewModel.agree()
                    install()
                }) {
                    Text(stringResource(R.string.action_continue))
                }
            },
            dismissButton = {
                TextButton(onClick = { pending = null }) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
        )
    }
    return { install -> if (!BuildConfig.FDROID || agreed) install() else pending = install }
}
