package dev.heyari.ari

import android.app.NotificationManager
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.util.Log
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.core.content.ContextCompat
import dagger.hilt.android.AndroidEntryPoint
import dev.heyari.ari.data.SettingsRepository
import dev.heyari.ari.oauth.AuthorizeCoordinator
import dev.heyari.ari.deeplink.skillDeepLinkRoute
import dev.heyari.ari.devices.HandedConversations
import dev.heyari.ari.listening.ListeningMode
import dev.heyari.ari.models.ModelUpdateNotifier
import dev.heyari.ari.notifications.AlertService
import dev.heyari.ari.skills.SkillUpdateNotifier
import dev.heyari.ari.ui.AriNavHost
import dev.heyari.ari.ui.Routes
import dev.heyari.ari.ui.theme.AriTheme
import dev.heyari.ari.updates.UpdatesRepository
import dev.heyari.ari.ui.settings.AdviceMode
import dev.heyari.ari.wakeword.FalseWakeMonitor
import dev.heyari.ari.wakeword.LadderReview
import dev.heyari.ari.wakeword.WakeWordService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    @Inject lateinit var authorizeCoordinator: AuthorizeCoordinator
    @Inject lateinit var settingsRepository: SettingsRepository
    @Inject lateinit var bugReportHandoff: dev.heyari.ari.bugreport.BugReportHandoff
    @Inject lateinit var updatesRepository: UpdatesRepository
    @Inject lateinit var engineHolder: dev.heyari.ari.di.EngineHolder

    // Channel, not SharedFlow: intents arrive before setContent runs, so we
    // need a buffer that survives until the NavHost collector shows up.
    // SharedFlow with replay=0 would drop the emission on the floor.
    private val deepLinkCommands = Channel<String>(
        capacity = 1,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )

    // Activity-lifetime scope for the launch-time bookkeeping (recordLaunch
    // does a DataStore write + cancels system notifications). We don't want
    // these tied to viewModelScope or a Compose effect because they should
    // run even if the user immediately presses back before the NavHost
    // commits its first composition.
    private val activityScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        logFsnPermission()

        if (isWakeWordIntent(intent)) {
            showOverLockScreen()
        }

        // The user is in-app: stamp lastLaunchedAt so the worker's
        // inactive-user gate stays accurate, and cancel any system
        // notifications about pending updates (the in-app banner takes
        // over from here).
        activityScope.launch { updatesRepository.recordLaunch() }

        handleWakeWordIntent(intent)
        handleSkillUpdatesIntent(intent)
        handleSkillDeepLinkIntent(intent)
        handleModelUpdatesIntent(intent)
        handleStopAlertIntent(intent)
        handleOpenChatIntent(intent)
        // The sensitivity notifications arrive here, not in onNewIntent: they
        // launch with CLEAR_TOP and no SINGLE_TOP, which recreates this
        // activity rather than delivering the intent to the running one.
        handleSensitivityIntent(intent)
        setContent {
            val pureBlack by settingsRepository.pureBlack.collectAsState(initial = false)
            AriTheme(pureBlack = pureBlack) {
                // An opaque backdrop behind the NavHost. Without it the window
                // background shows through wherever a screen doesn't paint,
                // and that background is the platform's, not the theme's.
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background,
                ) {
                    AriNavHost(
                        deepLinkCommands = deepLinkCommands.receiveAsFlow(),
                        settingsRepository = settingsRepository,
                        handoff = bugReportHandoff,
                    )
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (isWakeWordIntent(intent)) {
            showOverLockScreen()
        }
        handleWakeWordIntent(intent)
        handleSkillUpdatesIntent(intent)
        handleSkillDeepLinkIntent(intent)
        handleModelUpdatesIntent(intent)
        handleStopAlertIntent(intent)
        handleOpenChatIntent(intent)
        handleSensitivityIntent(intent)
    }

    override fun onResume() {
        super.onResume()
        // onCreate fires once per process, but the user can background +
        // foreground for days without restarting. Stamp lastLaunchedAt
        // here too so the inactive-user gate sees fresh activity on every
        // return-to-foreground.
        activityScope.launch { updatesRepository.recordLaunch() }
        // The user may have added a task list in their tasks app while we were
        // backgrounded; nothing broadcasts that, so re-read it here.
        engineHolder.refreshTaskListVocabulary()
        startListeningHostIfNeeded()
        // Back from the browser without finishing a sign-in. The engine thread
        // waiting on it holds the engine-wide mutex, so leaving it to time out
        // makes Ari deaf to everything for five minutes.
        if (authorizeCoordinator.onResumed()) {
            Log.i(TAG, "sign-in abandoned — released the engine")
        }
    }

    override fun onPause() {
        super.onPause()
        authorizeCoordinator.onBackgrounded()
    }

    /**
     * Anything short of [ListeningMode.NEVER] means the capture host should
     * exist — standing by with the microphone shut still counts, since only a
     * resident service can open the mic again later.
     *
     * It can go missing without the user doing anything: an app update
     * force-stops the process, and Android 14+ then refuses to start a
     * microphone-typed service from any background context, so boot receivers
     * and broadcasts can't put it back. Ari goes quietly deaf until someone
     * happens to poke a listening control. A resumed activity is the one
     * context the platform always allows, so spend it.
     */
    private fun startListeningHostIfNeeded() {
        if (WakeWordService.isRunning) return
        activityScope.launch {
            if (settingsRepository.listeningMode.first() == ListeningMode.NEVER) return@launch
            Log.i(TAG, "Capture host missing while listening is enabled — starting it")
            // Declined outright when the microphone isn't granted, which is
            // the normal state on a fresh install before onboarding finishes.
            WakeWordService.start(this@MainActivity)
        }
    }

    private fun handleSkillUpdatesIntent(intent: Intent?) {
        if (intent?.getBooleanExtra(SkillUpdateNotifier.EXTRA_OPEN_SKILLS, false) == true) {
            // trySend is fine — the channel has capacity 1 with DROP_OLDEST,
            // so it never suspends and the most recent intent always wins.
            deepLinkCommands.trySend(Routes.skills())
            intent.removeExtra(SkillUpdateNotifier.EXTRA_OPEN_SKILLS)
        }
    }

    private fun handleSkillDeepLinkIntent(intent: Intent?) {
        val route = skillDeepLinkRoute(intent?.data?.toString()) ?: return
        deepLinkCommands.trySend(route)
        // Clear so a config change / rotation doesn't re-fire the same deep link.
        intent?.data = null
    }

    private fun handleModelUpdatesIntent(intent: Intent?) {
        if (intent?.getBooleanExtra(ModelUpdateNotifier.EXTRA_OPEN_AUTO_UPDATE, false) == true) {
            deepLinkCommands.trySend(Routes.SETTINGS_AUTO_UPDATE)
            intent.removeExtra(ModelUpdateNotifier.EXTRA_OPEN_AUTO_UPDATE)
        }
    }

    /** A tap on a ringing alert's notification. */
    private fun handleStopAlertIntent(intent: Intent?) {
        val alertId = intent?.getStringExtra(AlertService.EXTRA_STOP_ALERT_ID) ?: return
        startService(AlertService.stopIntent(this, alertId))
        // Cleared so a rotation does not send the stop again.
        intent.removeExtra(AlertService.EXTRA_STOP_ALERT_ID)
    }

    /** A conversation handed to this phone by another device, or a tap on its notification. */
    private fun handleOpenChatIntent(intent: Intent?) {
        if (intent?.getBooleanExtra(HandedConversations.EXTRA_OPEN_CHAT, false) != true) return
        deepLinkCommands.trySend(Routes.CONVERSATION)
        intent.removeExtra(HandedConversations.EXTRA_OPEN_CHAT)
    }

    /** The two sensitivity notifications, which differ only in what they ask. */
    private fun handleSensitivityIntent(intent: Intent?) {
        val mode = when (intent?.action) {
            FalseWakeMonitor.ACTION_REVIEW_FALSE_WAKES -> AdviceMode.BURST
            LadderReview.ACTION_REVIEW_TIGHTENING -> AdviceMode.REVIEW
            else -> return
        }
        deepLinkCommands.trySend(Routes.wakeWordAdvice(mode))
        // Cleared so a rotation does not re-open the screen the user just left.
        intent.action = null
    }

    override fun onStop() {
        super.onStop()
        // Clear lock-screen flags when the activity is no longer visible.
        // This is critical: if left set, Android keeps Ari's UID at
        // IMPORTANCE_VISIBLE even with the screen off, which causes the next
        // wake word's full-screen intent to be suppressed (degraded to a
        // heads-up notification). Clearing here matches Dicio's behaviour.
        setShowWhenLocked(false)
        setTurnScreenOn(false)
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    private fun showOverLockScreen() {
        setShowWhenLocked(true)
        setTurnScreenOn(true)
        window.addFlags(
            WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
        )
        Log.i(TAG, "Showing over lock screen for wake word")
    }

    private fun isWakeWordIntent(intent: Intent?): Boolean {
        return intent?.getBooleanExtra(WakeWordService.EXTRA_WAKE_WORD_DETECTED, false) == true
    }

    private fun handleWakeWordIntent(intent: Intent?) {
        // Wake word events go straight to the system overlay (VoiceSession)
        // now — the activity doesn't need to react. We still set the lock-screen
        // flags above so the activity can still come up if the user taps the
        // notification fallback.
    }

    private fun logFsnPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            val nm = getSystemService(NotificationManager::class.java)
            val canFsn = nm.canUseFullScreenIntent()
            Log.i(TAG, "Full-screen intent permission: $canFsn")
        } else {
            Log.i(TAG, "Full-screen intent: not required (API < 34)")
        }
    }

    companion object {
        private const val TAG = "MainActivity"
    }
}
