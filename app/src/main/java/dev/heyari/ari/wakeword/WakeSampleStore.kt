package dev.heyari.ari.wakeword

import android.content.Context
import android.content.Intent
import android.util.Log
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.heyari.ari.BuildConfig
import dev.heyari.ari.audio.AudioClipStore
import dev.heyari.ari.audio.ClipStats
import dev.heyari.ari.audio.pcmBytes
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton
import uniffi.ari_ffi.FfiVoiceException
import uniffi.ari_ffi.FfiWakeSampleRecording
import uniffi.ari_ffi.FfiWakeSampleSegment
import uniffi.ari_ffi.FfiWakeSampleSummary
import uniffi.ari_ffi.listWakeSamples
import uniffi.ari_ffi.saveWakeSample

/**
 * Deliberately recorded wake-phrase audio, for the held-out evaluation set a
 * retrain is measured against. See
 * `docs/superpowers/specs/2026-09-10-wake-word-retrain-design.md` §4.
 *
 * The engine (ari-voice `wake_samples`) names, writes, caps and lists the
 * recordings; this owns the directory, and exports it through the share sheet
 * like every other capture directory. App-private storage.
 */
@Singleton
class WakeSampleStore @Inject constructor(
    @ApplicationContext context: Context,
) {
    private val dir = File(context.filesDir, DIR_NAME)
    private val clips = AudioClipStore(context, dir)

    /** Write what [recording] kept, as a recording made under [segment]. */
    /** Whether a file was written: nothing is when nothing was recorded. */
    fun save(recording: FfiWakeSampleRecording, segment: FfiWakeSampleSegment): Boolean =
        logSaved { recording.save(dir.path, segment, BuildConfig.VERSION_NAME) }

    /**
     * Write [pcm], recorded elsewhere, as a recording made under [segment],
     * with [marks] in milliseconds from its start.
     */
    fun save(pcm: ShortArray, segment: FfiWakeSampleSegment, marks: List<Long>): Boolean =
        logSaved { saveWakeSample(dir.path, pcmBytes(pcm), segment, marks, BuildConfig.VERSION_NAME) }

    fun stats(): ClipStats = clips.stats()

    /** Every recorded segment, newest first, for the settings list. */
    fun segments(): List<FfiWakeSampleSummary> = listWakeSamples(dir.path)

    fun clear() = clips.clear()

    fun shareIntent(): Intent? = clips.shareIntent()

    fun files(): List<File> = clips.files()

    private fun logSaved(save: () -> String?): Boolean {
        val wav = try {
            save()
        } catch (e: FfiVoiceException) {
            Log.w(TAG, "Could not save a wake sample: ${e.message}")
            return false
        }
        if (wav != null) Log.i(TAG, "Saved $wav")
        return wav != null
    }

    private companion object {
        const val TAG = "WakeSampleStore"
        const val DIR_NAME = "wake-samples"
    }
}
