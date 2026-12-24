package dev.heyari.ari.bugreport

import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import uniffi.ari_ffi.FfiBugReport
import uniffi.ari_ffi.FfiFiledReport
import uniffi.ari_ffi.FfiReplyCheck
import uniffi.ari_ffi.FfiSendOutcome
import uniffi.ari_ffi.FfiWithdrawal
import uniffi.ari_ffi.bugReportSend
import uniffi.ari_ffi.filedReportWithdraw
import uniffi.ari_ffi.filedReportsCheckReplies
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

private const val TAG = "BugReportClient"

/**
 * The engine's calls to the bug report endpoint on heyari.dev, off the main
 * thread. The engine files the report in three steps (create, upload, then
 * finalise), so an issue never points at attachments that failed to upload.
 */
@Singleton
class BugReportClient @Inject constructor() {

    suspend fun send(report: FfiBugReport): FfiSendOutcome = withContext(Dispatchers.IO) {
        bugReportSend(report, System.currentTimeMillis()).also { outcome ->
            when (outcome) {
                is FfiSendOutcome.Rejected -> Log.e(TAG, "report refused: ${outcome.reason}")
                is FfiSendOutcome.Failed -> Log.w(TAG, "report could not be sent: ${outcome.reason}")
                is FfiSendOutcome.Filed -> Unit
            }
        }
    }

    /**
     * Withdraws a filed report: erases the stored files and redacts the public
     * issue. An expired report counts as withdrawn without asking the server.
     */
    suspend fun withdraw(report: FfiFiledReport): FfiWithdrawal = withContext(Dispatchers.IO) {
        filedReportWithdraw(report, System.currentTimeMillis()).also { outcome ->
            when (outcome) {
                is FfiWithdrawal.Refused -> Log.w(TAG, "withdrawal refused: ${outcome.reason}")
                is FfiWithdrawal.Failed -> Log.w(TAG, "withdrawal failed: ${outcome.reason}")
                FfiWithdrawal.Withdrawn -> Unit
            }
        }
    }

    /** How many people have replied on each unexpired report. */
    suspend fun checkReplies(reports: List<FfiFiledReport>): FfiReplyCheck = withContext(Dispatchers.IO) {
        filedReportsCheckReplies(reports, System.currentTimeMillis())
    }
}

/** Staged files live in the cache, so a failed send leaves nothing behind. */
fun stagingDir(cacheDir: File): File = File(cacheDir, "bug-report").apply { mkdirs() }
