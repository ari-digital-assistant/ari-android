package dev.heyari.ari.reporting

import android.content.Context
import android.util.Log
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.WorkerParameters
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import uniffi.ari_ffi.FfiContentReport
import uniffi.ari_ffi.FfiContentReportCategory
import uniffi.ari_ffi.FfiContentReportKind
import uniffi.ari_ffi.FfiDelivery
import uniffi.ari_ffi.contentReportSend

/**
 * Posts one content report to the reporting endpoint, through the engine
 * (ari-voice `content_report`), which builds the body and makes the call.
 *
 * Play's AI-Generated Content policy requires reporting to reach the developer
 * "without needing to exit the app", so this is a real request rather than a
 * share sheet or a mailto:. Nothing about the user goes with it beyond what
 * the dialog showed them.
 */
@HiltWorker
class ReportWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted params: WorkerParameters,
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        when (contentReportSend(report(inputData))) {
            FfiDelivery.DELIVERED -> {
                Log.i(TAG, "report delivered")
                Result.success()
            }
            // Blank, or refused with a 4xx: just as wrong next time, so
            // retrying would burn battery to be refused identically.
            FfiDelivery.REFUSED -> {
                Log.e(TAG, "report refused, not retrying")
                Result.failure()
            }
            // The user has been told it is sent, so it had better go.
            FfiDelivery.RETRY -> {
                Log.w(TAG, "report could not be sent, will retry")
                Result.retry()
            }
        }
    }

    private companion object {
        const val TAG = "ReportWorker"

        /**
         * The report as [ReportSender] queued it. Kinds and categories are
         * stored by wire name, which is the enum's name in lower case, so a
         * report queued by an older build still reads.
         */
        fun report(data: Data) = FfiContentReport(
            kind = data.getString(ReportSender.KEY_KIND)
                ?.let { runCatching { FfiContentReportKind.valueOf(it.uppercase()) }.getOrNull() }
                ?: FfiContentReportKind.RESPONSE,
            category = data.getString(ReportSender.KEY_CATEGORY)
                ?.let { runCatching { FfiContentReportCategory.valueOf(it.uppercase()) }.getOrNull() }
                ?: FfiContentReportCategory.OTHER,
            text = data.getString(ReportSender.KEY_TEXT).orEmpty(),
            prompt = data.getString(ReportSender.KEY_PROMPT),
            note = data.getString(ReportSender.KEY_NOTE),
            skillId = data.getString(ReportSender.KEY_SKILL_ID),
            appVersion = data.getString(ReportSender.KEY_APP_VERSION),
        )
    }
}
