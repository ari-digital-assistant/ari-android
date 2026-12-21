package dev.heyari.ari.wakeword

import android.content.Context
import android.os.SystemClock
import android.util.Log
import androidx.annotation.StringRes
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.heyari.ari.R
import dev.heyari.ari.audio.ListenFeed
import dev.heyari.ari.audio.pcmBytes
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import javax.inject.Inject
import javax.inject.Singleton
import uniffi.ari_ffi.FfiSampleBackground
import uniffi.ari_ffi.FfiSampleDistance
import uniffi.ari_ffi.FfiSessionTake
import uniffi.ari_ffi.FfiTakeKind
import uniffi.ari_ffi.FfiTunedSession
import uniffi.ari_ffi.FfiTuningProgress
import uniffi.ari_ffi.FfiVoiceException
import uniffi.ari_ffi.FfiWakeModelFiles
import uniffi.ari_ffi.FfiWakeSampleSegment
import uniffi.ari_ffi.FfiWakeWordModel
import uniffi.ari_ffi.scoreTuningSession
import uniffi.ari_ffi.tuningSchedule
import uniffi.ari_ffi.tuningTakeKinds
import uniffi.ari_ffi.wakeModelFiles

/** One prompt in a session: what to say, and whether it should wake Ari. */
data class Take(val kind: FfiTakeKind, @StringRes val promptRes: Int)

/**
 * Chooses a sensitivity by measuring it, rather than asking the user to guess
 * what "Medium" means for their voice in their kitchen. The schedule, the
 * order of the takes and the measuring are the engine's (ari-voice
 * `tuning`); this records the session, plays the cues and keeps the
 * recording.
 *
 * The audio comes off [ListenFeed] for the same reason [WakeSampleRecorder]
 * takes it from there: a setting tuned on a different microphone path is a
 * setting tuned for a phone nobody owns. Arming the bus also suppresses wake
 * detection, so saying the phrase five times does not start five voice turns.
 */
@Singleton
class SensitivityTuner @Inject constructor(
    @ApplicationContext private val context: Context,
    private val listenFeed: ListenFeed,
    private val samples: WakeSampleStore,
) {
    sealed interface State {
        data object Idle : State

        /**
         * Listening to the room before the first prompt. Not politeness: the
         * engine refuses to report anything for its first
         * MIN_SLICES_BEFORE_DETECTION frames, so an attempt with no run-in
         * behind it cannot be heard however clearly it was spoken.
         */
        data class WarmingUp(val secondsLeft: Int, val level: Float) : State

        /** Between prompts. The pause stops two takes running together. */
        data class GetReady(val attempt: Int, val total: Int, val prompt: Take) : State

        data class Listening(
            val attempt: Int,
            val total: Int,
            val level: Float,
            val prompt: Take,
        ) : State

        /**
         * Searching each take for the cutoff it stops firing at. Carries
         * progress because it is no longer instant: finding a threshold costs
         * several passes per take, and a spinner with no end in sight reads as
         * a hang.
         */
        data class Scoring(val done: Int, val total: Int) : State

        data class Problem(val problem: RecorderProblem) : State
    }

    private val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())
    private val _state = MutableStateFlow<State>(State.Idle)
    val state: StateFlow<State> = _state.asStateFlow()

    @Volatile
    private var job: Job? = null

    private var owningBus = false

    /**
     * Record [takes] for session [id] and score them.
     *
     * Returns null when the microphone never produced audio or somebody else
     * holds the bus — both of which the caller has to tell the user about,
     * because neither is fixable from this screen.
     */
    fun tune(id: Int, takes: List<Take>, model: FfiWakeWordModel, onDone: (FfiTunedSession?) -> Unit) {
        if (job != null) return
        job = scope.launch {
            try {
                onDone(run(id, takes, model))
            } finally {
                releaseBus()
                _state.value = State.Idle
                job = null
            }
        }
    }

    fun cancel() {
        job?.cancel()
        releaseBus()
    }

    @Synchronized
    private fun claimBus(): Channel<ShortArray>? {
        // Two seconds of rewind, which is everything the ring buffer holds, so
        // the run-in starts before the user has finished tapping the button.
        val channel = listenFeed.arm(2f) ?: return null
        owningBus = true
        return channel
    }

    @Synchronized
    private fun releaseBus() {
        if (!owningBus) return
        owningBus = false
        listenFeed.disarm()
    }

    private suspend fun run(id: Int, takes: List<Take>, model: FfiWakeWordModel): FfiTunedSession? {
        val channel = claimBus()
        if (channel == null) {
            _state.value = State.Problem(RecorderProblem.BUS_BUSY)
            return null
        }
        // Checked before the first prompt, not after: there is no point asking
        // somebody to say the phrase five times into a microphone nobody opened.
        if (withTimeoutOrNull(AUDIO_TIMEOUT_MS) { channel.receive() } == null) {
            Log.w(TAG, "No audio within ${AUDIO_TIMEOUT_MS}ms — wake service is not capturing")
            _state.value = State.Problem(RecorderProblem.MIC_NOT_RUNNING)
            return null
        }

        // One continuous recording for the whole session, exactly as the phone
        // hears it. Each attempt is then scored with the audio that preceded it
        // still in front of it, which is the only way the engine is past its
        // warm-up by the time the phrase arrives.
        val session = ArrayList<ShortArray>()
        val windows = ArrayList<IntRange>()
        val schedule = tuningSchedule()
        val runInMs = schedule.runInMs.toLong()

        collect(channel, session, runInMs) { elapsed, level ->
            State.WarmingUp(((runInMs - elapsed) / 1000L).toInt() + 1, level)
        }
        // Everything recorded before the first prompt: the room, with nobody
        // saying the phrase, which every take is scored after.
        val runInSamples = session.sumOf { it.size }
        TuningCues().use { cues ->
            takes.forEachIndexed { index, take ->
                val attempt = index + 1
                cues.getReady()
                collect(channel, session, schedule.getReadyMs.toLong()) { _, _ ->
                    State.GetReady(attempt, takes.size, take)
                }
                // The screen says "now" with the beep, but the attempt starts
                // once the beep is out of the room: the microphone hears the
                // speaker, and an attempt is meant to hold the person alone.
                cues.sayIt()
                collect(channel, session, TuningCues.BEEP_MS + schedule.cueClearanceMs.toLong()) { _, level ->
                    State.Listening(attempt, takes.size, level, take)
                }
                val start = session.sumOf { it.size }
                collect(channel, session, schedule.takeMs.toLong()) { _, level ->
                    State.Listening(attempt, takes.size, level, take)
                }
                windows += start until session.sumOf { it.size }
            }
        }
        releaseBus()

        _state.value = State.Scoring(0, takes.size)
        val pcm = flatten(session)

        // Kept, because what the tuner heard and what the same audio scores
        // offline are two different questions, and the only way to tell them
        // apart is to have the recording. Marks land at the end of each attempt
        // window, which is where the off-device split expects them.
        // Only the phrase takes are marked. A mark means "the wake phrase was
        // said here", and the off-device harness scores recall against exactly
        // that; marking the decoys too would file half this recording as takes
        // the model failed to hear, which is the opposite of what they are.
        samples.save(
            pcm = pcm,
            segment = FfiWakeSampleSegment(
                setName = "session-$id",
                phrase = "tuning",
                room = "tuning",
                distance = FfiSampleDistance.NEAR,
                background = FfiSampleBackground.QUIET,
            ),
            marks = windows.filterIndexed { index, _ -> takes[index].kind == FfiTakeKind.PHRASE }
                .map { it.last * 1000L / SAMPLE_RATE },
        )

        val files = modelFiles(model) ?: return null
        val recorded = windows.mapIndexed { index, window ->
            FfiSessionTake(takes[index].kind, window.first.toULong(), (window.last + 1).toULong())
        }
        val progress = object : FfiTuningProgress {
            override fun scored(done: UInt, total: UInt) {
                _state.value = State.Scoring(done.toInt(), total.toInt())
            }
        }
        return try {
            scoreTuningSession(id, model, files, pcmBytes(pcm), runInSamples.toULong(), recorded, progress)
        } catch (e: FfiVoiceException) {
            Log.e(TAG, "Could not score session $id: ${e.message}")
            null
        }
    }

    /** Drains [channel] into [into] for [durationMs], reporting progress. */
    private suspend fun collect(
        channel: Channel<ShortArray>,
        into: MutableList<ShortArray>,
        durationMs: Long,
        state: (elapsed: Long, level: Float) -> State,
    ) {
        val startedAt = SystemClock.elapsedRealtime()
        while (true) {
            val elapsed = SystemClock.elapsedRealtime() - startedAt
            if (elapsed >= durationMs) return
            val chunk = channel.receiveCatching().getOrNull() ?: return
            into += chunk
            _state.value = state(elapsed, levelOf(chunk))
        }
    }

    private fun flatten(chunks: List<ShortArray>): ShortArray {
        val pcm = ShortArray(chunks.sumOf { it.size })
        var offset = 0
        for (part in chunks) {
            part.copyInto(pcm, offset)
            offset += part.size
        }
        return pcm
    }

    /** The model's files, read once per session and shared by every engine the scoring builds. */
    private fun modelFiles(model: FfiWakeWordModel): FfiWakeModelFiles? = try {
        val bytes = wakeModelFiles(model).map { name -> context.assets.open(name).use { it.readBytes() } }
        FfiWakeModelFiles(bytes[0], bytes.getOrNull(1), bytes.getOrNull(2))
    } catch (e: Exception) {
        Log.e(TAG, "Failed to load ${model.assetFilename} for tuning", e)
        null
    }

    private fun levelOf(chunk: ShortArray): Float {
        if (chunk.isEmpty()) return 0f
        var sum = 0.0
        for (sample in chunk) {
            val value = sample.toDouble()
            sum += value * value
        }
        val rms = Math.sqrt(sum / chunk.size)
        if (rms <= 0.0) return 0f
        val db = 20.0 * Math.log10(rms / Short.MAX_VALUE.toDouble())
        return ((db - FLOOR_DB) / -FLOOR_DB).toFloat().coerceIn(0f, 1f)
    }

    companion object {
        private const val TAG = "SensitivityTuner"

        private const val AUDIO_TIMEOUT_MS = 1_000L
        private const val SAMPLE_RATE = 16000L
        private const val FLOOR_DB = -60.0

        /**
         * The prompts for one session, in the order the engine asks for
         * [kinds], each decoy drawn fresh and never twice: a repeated decoy
         * measures one sentence twice.
         */
        fun takeList(kinds: List<FfiTakeKind> = tuningTakeKinds()): List<Take> {
            val decoys = DECOY_PROMPTS.shuffled().iterator()
            return kinds.map { kind ->
                when (kind) {
                    FfiTakeKind.PHRASE -> Take(kind, R.string.sensitivity_tuning_prompt_phrase)
                    FfiTakeKind.DECOY -> Take(kind, decoys.next())
                }
            }
        }

        /**
         * Four near-misses and four ordinary sentences. English source strings
         * only; a translator replaces them with words that collide with the
         * wake phrase in their own language, which is not something that
         * survives translation word for word.
         */
        private val DECOY_PROMPTS = listOf(
            R.string.sensitivity_tuning_decoy_hey_harry,
            R.string.sensitivity_tuning_decoy_hey_there,
            R.string.sensitivity_tuning_decoy_okay_already,
            R.string.sensitivity_tuning_decoy_hey_are_you,
            R.string.sensitivity_tuning_decoy_whats_the_time,
            R.string.sensitivity_tuning_decoy_put_the_kettle_on,
            R.string.sensitivity_tuning_decoy_see_you_tomorrow,
            R.string.sensitivity_tuning_decoy_where_did_i_put,
        )
    }
}
