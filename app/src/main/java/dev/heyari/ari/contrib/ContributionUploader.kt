package dev.heyari.ari.contrib

import android.content.Context
import android.util.Log
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.heyari.ari.data.SettingsRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import uniffi.ari_ffi.FfiContribHost
import uniffi.ari_ffi.FfiDeleteOutcome
import uniffi.ari_ffi.FfiLogLevel
import uniffi.ari_ffi.FfiRecordingChoices
import uniffi.ari_ffi.FfiSweepOutcome
import uniffi.ari_ffi.contribDeleteAll
import uniffi.ari_ffi.contribSeal
import uniffi.ari_ffi.contribSweep
import javax.inject.Inject
import javax.inject.Singleton

private const val TAG = "ContributionUploader"

/**
 * Sends new capture clips to the contribution corpus, and erases them on
 * request.
 *
 * Which clips go, and the calls that send and erase them, are the engine's
 * (`ari_voice::contrib`). This keeps what the engine needs between runs: each
 * capture directory's watermark and the contributor id. It reads the user's
 * switches at every run, so a switch turned off between windows takes effect
 * immediately.
 */
@Singleton
class ContributionUploader @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val settingsRepository: SettingsRepository,
) {

    /**
     * Called on the thread running the engine call, which waits for each
     * write to land before it moves on.
     */
    private val host = object : FfiContribHost {
        override fun contributorId(): String = runBlocking { settingsRepository.contributorId() }

        override fun watermark(dirName: String): String? =
            runBlocking { settingsRepository.contributionWatermark(dirName).first() }

        override fun setWatermark(dirName: String, stem: String) {
            runBlocking { settingsRepository.setContributionWatermark(dirName, stem) }
        }

        override fun shared() {
            runBlocking { settingsRepository.setHasSharedRecordings(true) }
        }

        override fun log(level: FfiLogLevel, message: String) {
            when (level) {
                FfiLogLevel.TRACE, FfiLogLevel.DEBUG -> Log.d(TAG, message)
                FfiLogLevel.INFO -> Log.i(TAG, message)
                FfiLogLevel.WARN -> Log.w(TAG, message)
                FfiLogLevel.ERROR -> Log.e(TAG, message)
            }
        }
    }

    private suspend fun keepChoices(): FfiRecordingChoices = FfiRecordingChoices(
        wake = settingsRepository.keepWakeAudio.first(),
        falseTrigger = settingsRepository.keepFalseTriggerAudio.first(),
        command = settingsRepository.keepUtteranceAudio.first(),
        everything = settingsRepository.keepEverythingAudio.first(),
    )

    private suspend fun shareChoices(): FfiRecordingChoices = FfiRecordingChoices(
        wake = settingsRepository.shareWakeAudio.first(),
        falseTrigger = settingsRepository.shareFalseTriggerAudio.first(),
        command = settingsRepository.shareUtteranceAudio.first(),
        everything = settingsRepository.shareEverythingAudio.first(),
    )

    /**
     * Start or stop the periodic sweep to match the user's choices. Called on
     * app start and whenever a share toggle moves, so an install that opted in
     * months ago keeps contributing and one that opted out stops costing
     * anything.
     */
    suspend fun syncSchedule() {
        if (shareChoices().isEmpty()) {
            ContributionWorker.cancel(context)
        } else {
            ContributionWorker.schedule(context)
        }
    }

    /** Seal the categories a freshly enabled share switch covers ([contribSeal]). */
    suspend fun sealExistingClips(enabled: FfiRecordingChoices) = withContext(Dispatchers.IO) {
        contribSeal(context.filesDir.path, enabled, host)
    }

    suspend fun sweep(): FfiSweepOutcome {
        val keep = keepChoices()
        val share = shareChoices()
        val locale = settingsRepository.activeLocale.first()
        return withContext(Dispatchers.IO) {
            contribSweep(context.filesDir.path, keep, share, locale, host)
        }
    }

    /**
     * Erase everything this contributor has sent, and stop sending more.
     *
     * Turning the share toggles off is part of the operation rather than a
     * separate step the user has to remember: deleting while still sharing
     * would simply re-upload the same clips on the next Wi-Fi window. The
     * watermarks are kept for the same reason — clearing them would offer
     * every clip still on disk a second time, which is precisely the audio the
     * user just asked us to forget. The contributor id is kept too, so someone
     * who opts back in later can still delete what they send from then on.
     */
    suspend fun deleteEverythingShared(): FfiDeleteOutcome {
        val contributorId = settingsRepository.contributorId()
        val outcome = withContext(Dispatchers.IO) { contribDeleteAll(contributorId) }
        if (outcome !is FfiDeleteOutcome.Erased) return outcome
        settingsRepository.setShareWakeAudio(false)
        settingsRepository.setShareFalseTriggerAudio(false)
        settingsRepository.setShareUtteranceAudio(false)
        settingsRepository.setShareEverythingAudio(false)
        settingsRepository.setHasSharedRecordings(false)
        ContributionWorker.cancel(context)
        return outcome
    }
}
