package dev.heyari.ari.ui.bugreport

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.heyari.ari.bugreport.BugReportClient
import dev.heyari.ari.data.SettingsRepository
import uniffi.ari_ffi.FfiFiledReport
import uniffi.ari_ffi.FfiWithdrawal
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class MyReportsUiState(
    val reports: List<FfiFiledReport> = emptyList(),
    val withdrawing: String? = null,
    val confirming: FfiFiledReport? = null,
    val failed: Boolean = false,
)

@HiltViewModel
class MyReportsViewModel @Inject constructor(
    private val settings: SettingsRepository,
    private val client: BugReportClient,
) : ViewModel() {

    private val _state = MutableStateFlow(MyReportsUiState())
    val state: StateFlow<MyReportsUiState> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            settings.filedReports.collect { reports ->
                _state.update { it.copy(reports = reports) }
            }
        }
    }

    fun confirm(report: FfiFiledReport) = _state.update { it.copy(confirming = report, failed = false) }

    fun dismiss() = _state.update { it.copy(confirming = null) }

    /**
     * Withdraws a report: the server erases the files it holds and redacts the
     * public issue. An expired report is dropped without asking the server:
     * the engine counts it as withdrawn, since its files are already gone.
     */
    fun withdraw(report: FfiFiledReport) {
        _state.update { it.copy(confirming = null, withdrawing = report.reportId, failed = false) }
        viewModelScope.launch {
            if (client.withdraw(report) == FfiWithdrawal.Withdrawn) {
                settings.removeFiledReport(report.reportId)
                _state.update { it.copy(withdrawing = null) }
            } else {
                // The row stays. Removing it locally would strand a report the
                // server still holds, with the only token that could withdraw
                // it thrown away.
                _state.update { it.copy(withdrawing = null, failed = true) }
            }
        }
    }
}
