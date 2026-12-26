package dev.heyari.ari.model

import dev.heyari.ari.data.SetupGaps
import dev.heyari.ari.listening.ListeningMode
import dev.heyari.ari.llm.LlmDownloadState
import dev.heyari.ari.stt.ModelDownloadState
import uniffi.ari_ffi.FfiDayPart
import uniffi.ari_ffi.FfiWelcome
import uniffi.ari_ffi.FfiWelcomeFace

data class ConversationState(
    val inputText: String = "",
    /**
     * The microphone is genuinely open right now. Under listening modes this is
     * no longer the same as "Ari is switched on": a service standing by for a
     * schedule or a charger is running with the mic closed, and both the top-bar
     * control and the ambient aura should say so.
     */
    val isListening: Boolean = false,
    /** The armed wake phrase, e.g. "Hey Ari", for the composer's placeholder. */
    val wakePhrase: String = "Hey Ari",
    /** Drives which segment of the top-bar [dev.heyari.ari.ui.conversation.ListeningModeSwitch] is selected. */
    val listeningMode: ListeningMode = ListeningMode.DEFAULT,
    val wakeWordDetected: Boolean = false,
    val needsSetup: Boolean = false,
    /** False until startup checks have finished — prevents the onboarding card flashing on launch. */
    val setupChecked: Boolean = false,
    val sttDownload: ModelDownloadState = ModelDownloadState.Idle,
    val llmDownload: LlmDownloadState = LlmDownloadState.Idle,
    /**
     * True when the user picked the Cloud assistant option during
     * onboarding but hasn't yet installed and activated a cloud
     * assistant skill — drives an empty-state hint card directing
     * them to the Skills browser. Cleared once they activate any
     * assistant (cloud or otherwise) or revisit onboarding and pick
     * a non-cloud option.
     */
    val needsCloudAssistantSetup: Boolean = false,
    /**
     * True when the onboarding wizard finished with Schedule or Places ticked
     * under Custom listening but nothing actually configured — the wizard has
     * no room for a time picker or a map. Drives a reminder card, cleared once
     * a schedule or place exists (or the condition is unticked).
     */
    val needsListeningSetup: Boolean = false,
    /** Grants and keys the settings need that this phone doesn't have. Each drives a reminder card. */
    val setupGaps: SetupGaps = SetupGaps(),
    /**
     * Transient "still working" signal. Flipped true when processInput
     * blocks past [dev.heyari.ari.ui.conversation.ConversationViewModel]'s
     * still-working threshold, driving the animated [ThinkingIndicator]
     * bubble; cleared the moment the response lands. Never persisted to
     * the conversation log — it must not survive into the record.
     */
    val isThinking: Boolean = false,
    /** True while an in-place dictation session is streaming into the composer. */
    val isDictating: Boolean = false,
    /** True once the STT model is loaded — gates the composer mic button. */
    val sttReady: Boolean = false,
    /**
     * What the empty conversation shows, from the engine's `welcome`: bare
     * with a browse-skills card, or a greeting and suggestions. Worded in
     * the composable. Computed off-thread in
     * [dev.heyari.ari.ui.conversation.ConversationViewModel].
     */
    val welcome: FfiWelcome = FfiWelcome(
        face = FfiWelcomeFace.BARE,
        name = null,
        dayPart = FfiDayPart.MORNING,
        suggestions = emptyList(),
    ),
    /** Whether an assistant can answer now, null until the engine has said.
     *  The empty conversation offers to chat only while it can. */
    val canChat: Boolean? = null,
)
