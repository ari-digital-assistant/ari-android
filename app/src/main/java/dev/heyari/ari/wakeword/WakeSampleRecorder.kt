package dev.heyari.ari.wakeword

import android.util.Log
import androidx.annotation.StringRes
import dev.heyari.ari.R
import dev.heyari.ari.audio.ListenFeed
import dev.heyari.ari.audio.pcmBytes
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import javax.inject.Inject
import javax.inject.Singleton
import uniffi.ari_ffi.FfiWakeSampleProgress
import uniffi.ari_ffi.FfiWakeSampleRecording
import uniffi.ari_ffi.FfiWakeSampleSegment

/** Why a session could not start. Each one needs a different fix from the user. */
enum class RecorderProblem(@StringRes val messageRes: Int) {
    /** No audio arrived: the wake service is not holding the mic. */
    MIC_NOT_RUNNING(R.string.wake_samples_problem_mic),

    /** Something else already owns the capture bus — a voice turn, most likely. */
    BUS_BUSY(R.string.wake_samples_problem_busy),
}

/**
 * Records one segment of wake-phrase audio through the wake word service's own
 * microphone. The take counter, the level, the countdown and the ten-minute
 * ceiling are the engine's (ari-voice `wake_samples`); this drives the feed
 * into it and shows what it says.
 *
 * It reads [ListenFeed] rather than opening its own `AudioRecord`, which is the
 * entire point: the evaluation set has to come down the same path production
 * audio does, and sharing the producer makes that true by construction instead
 * of by keeping two sets of capture flags in step. Arming the feed also
 * suppresses wake detection for free (the engine never wakes while a feed is
 * armed), so saying the phrase forty times does not launch forty voice turns.
 *
 * A singleton so a session survives the settings page going away, and so a
 * second page cannot start a competing one.
 */
@Singleton
class WakeSampleRecorder @Inject constructor(
    private val listenFeed: ListenFeed,
    private val store: WakeSampleStore,
) {
    sealed interface State {
        data object Idle : State

        /**
         * Armed and confirmed live, giving the speaker time to walk into
         * position. Skipped entirely when the countdown is switched off.
         */
        data class CountingDown(val secondsLeft: Int, val level: Float) : State

        data class Recording(
            val elapsedMs: Long,
            val level: Float,
            val utterances: Int,
            /** Takes the speaker has flagged with [mark]. */
            val marks: Int,
            /** Share of the recording so far at speaking level. */
            val loudPercent: Int,
            /** Too quiet to be worth keeping: the speaker should move or speak up. */
            val tooQuiet: Boolean,
        ) : State

        data class Problem(val problem: RecorderProblem) : State
    }

    private val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())
    private val _state = MutableStateFlow<State>(State.Idle)
    val state: StateFlow<State> = _state.asStateFlow()

    /**
     * One event per segment written to disk. A segment stopped during the
     * countdown, or one that fails to write, sends none, so a counter of
     * segments recorded counts only the ones that exist.
     */
    private val _saved = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val saved: SharedFlow<Unit> = _saved.asSharedFlow()

    @Volatile
    private var job: Job? = null

    /**
     * Whether this recorder is the current owner of the capture bus.
     *
     * [stop] must never disarm a bus it does not hold. A segment that ends on
     * its own at the ten-minute ceiling releases the bus while the Stop
     * button is still on screen, so a late tap would otherwise land on whatever
     * armed it next, and the obvious next claimant is a voice turn's STT.
     * Guarded rather than merely checked, because the ceiling fires on the
     * drain coroutine and the tap arrives on the main thread.
     */
    private var owningBus = false

    /**
     * The recording in progress, for [mark] on the main thread. Set and
     * cleared under the lock [mark] takes, so a late tap never reaches a
     * recording that has been freed.
     */
    private var recording: FfiWakeSampleRecording? = null

    fun start(segment: FfiWakeSampleSegment, countdown: Boolean) {
        if (job != null) return
        job = scope.launch {
            try {
                record(segment, countdown)
            } finally {
                releaseBus()
                job = null
            }
        }
    }

    /**
     * Flag that a take was just spoken. Optional — a segment with no marks is
     * still usable, it just has to be split on energy alone.
     */
    @Synchronized
    fun mark() {
        recording?.mark()
    }

    /** Ends the segment and writes it. Closing the channel is what stops the drain. */
    fun stop() = releaseBus()

    @Synchronized
    private fun claimBus(): Channel<ShortArray>? {
        val channel = listenFeed.arm(0f) ?: return null
        owningBus = true
        return channel
    }

    @Synchronized
    private fun releaseBus() {
        if (!owningBus) return
        owningBus = false
        listenFeed.disarm()
    }

    /** Clears a [State.Problem] so the page can offer the start button again. */
    fun acknowledgeProblem() {
        if (_state.value is State.Problem) _state.value = State.Idle
    }

    private suspend fun record(segment: FfiWakeSampleSegment, countdown: Boolean) {
        val channel = claimBus()
        if (channel == null) {
            _state.value = State.Problem(RecorderProblem.BUS_BUSY)
            return
        }
        // Before the countdown, not after: if the mic is not running there is
        // no point sending anybody to the far corner of the kitchen first.
        val first = withTimeoutOrNull(AUDIO_TIMEOUT_MS) { channel.receive() }
        if (first == null) {
            Log.w(TAG, "No audio within ${AUDIO_TIMEOUT_MS}ms — wake service is not capturing")
            _state.value = State.Problem(RecorderProblem.MIC_NOT_RUNNING)
            return
        }
        FfiWakeSampleRecording(countdown).use { recording ->
            synchronized(this) { this.recording = recording }
            try {
                drain(channel, first, recording)
            } finally {
                synchronized(this) { this.recording = null }
            }
            val saved = store.save(recording, segment)
            // Idle only once the file is there, so a page that re-reads the
            // list on Idle finds it.
            _state.value = State.Idle
            if (saved) _saved.tryEmit(Unit)
        }
    }

    private suspend fun drain(channel: Channel<ShortArray>, first: ShortArray, recording: FfiWakeSampleRecording) {
        var chunk: ShortArray? = first
        while (chunk != null) {
            _state.value = stateOf(recording.push(pcmBytes(chunk)))
            if (recording.isFull()) {
                Log.i(TAG, "Segment hit the ten-minute ceiling, stopping")
                return
            }
            chunk = channel.receiveCatching().getOrNull()
        }
    }

    private fun stateOf(progress: FfiWakeSampleProgress): State = when (progress) {
        is FfiWakeSampleProgress.CountingDown -> State.CountingDown(
            secondsLeft = progress.secondsLeft.toInt(),
            level = progress.level,
        )
        is FfiWakeSampleProgress.Recording -> State.Recording(
            elapsedMs = progress.elapsedMs,
            level = progress.level,
            utterances = progress.takes.toInt(),
            marks = progress.marks.toInt(),
            loudPercent = progress.loudPercent.toInt(),
            tooQuiet = progress.tooQuiet,
        )
    }

    private companion object {
        const val TAG = "WakeSampleRecorder"
        const val AUDIO_TIMEOUT_MS = 1_000L
    }
}
