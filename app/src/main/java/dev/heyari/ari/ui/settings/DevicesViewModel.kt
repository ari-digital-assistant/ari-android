package dev.heyari.ari.ui.settings

import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.heyari.ari.R
import dev.heyari.ari.assistant.AssistantRole
import dev.heyari.ari.devices.PairedDevices
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import uniffi.ari_ffi.FfiDevicesException
import uniffi.ari_ffi.FfiPairedDevice

/** Where pairing with a computer has got to. */
sealed interface Pairing {
    data object Idle : Pairing
    data object Working : Pairing
    data class Paired(val name: String) : Pairing
    data class Failed(@StringRes val message: Int) : Pairing
}

@HiltViewModel
class DevicesViewModel @Inject constructor(
    private val devices: PairedDevices,
    private val assistantRole: AssistantRole,
) : ViewModel() {

    val state: StateFlow<PairedDevices.State> = devices.state

    private val _pairing = MutableStateFlow<Pairing>(Pairing.Idle)
    val pairing: StateFlow<Pairing> = _pairing.asStateFlow()

    /** A device that couldn't be removed, to say so once. */
    private val _removalFailed = MutableStateFlow<String?>(null)
    val removalFailed: StateFlow<String?> = _removalFailed.asStateFlow()

    /** The last code that failed, so a camera still pointed at it doesn't try it every frame. */
    private var failedCode: String? = null

    fun scanned(text: String) {
        if (text == failedCode) return
        pair(text) { devices.pair(text) }
    }

    fun typed(code: String) = pair(code) { devices.pairByCode(code) }

    private fun pair(code: String, pairing: suspend () -> FfiPairedDevice) {
        if (_pairing.value == Pairing.Working || _pairing.value is Pairing.Paired) return
        _pairing.value = Pairing.Working
        viewModelScope.launch {
            _pairing.value = try {
                Pairing.Paired(pairing().name)
            } catch (e: FfiDevicesException) {
                failedCode = code
                Pairing.Failed(message(e))
            }
        }
    }

    /** Try again after a failure. */
    fun again() {
        failedCode = null
        _pairing.value = Pairing.Idle
    }

    /**
     * As the default assistant, Ari stays running with the wake word off, so
     * paired devices stay in touch. Otherwise Android may close it.
     */
    fun isDefaultAssistant(): Boolean = assistantRole.isDefaultAssistant()

    /** Nearby devices has just been allowed. */
    fun bluetoothAllowed() = devices.bluetoothAllowed()

    fun rename(name: String) {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return
        viewModelScope.launch { devices.rename(trimmed) }
    }

    fun remove(device: FfiPairedDevice) {
        viewModelScope.launch {
            try {
                devices.remove(device.id)
            } catch (e: FfiDevicesException) {
                _removalFailed.value = device.name
            }
        }
    }

    fun consumeRemovalFailed() {
        _removalFailed.value = null
    }

    @StringRes
    private fun message(e: FfiDevicesException): Int = when (e) {
        is FfiDevicesException.NotAnInvite -> R.string.devices_error_not_ari
        is FfiDevicesException.InviteGone -> R.string.devices_error_gone
        is FfiDevicesException.NotACode -> R.string.devices_error_digits
        is FfiDevicesException.OtherAlreadyPaired -> R.string.devices_error_other_paired
        is FfiDevicesException.Failed -> R.string.devices_error_failed
    }
}
