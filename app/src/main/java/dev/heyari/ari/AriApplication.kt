package dev.heyari.ari

import android.app.Application
import android.app.LocaleManager
import android.content.ComponentCallbacks2
import android.content.Intent
import android.os.Build
import android.os.LocaleList
import android.util.Log
import androidx.hilt.work.HiltWorkerFactory
import androidx.work.Configuration
import dagger.hilt.android.HiltAndroidApp
import dev.heyari.ari.bugreport.CrashRecorder
import dev.heyari.ari.bugreport.ReportReplyWorker
import dev.heyari.ari.contrib.ContributionUploader
import dev.heyari.ari.data.AutoUpdatePreferences
import dev.heyari.ari.data.SettingsRepository
import dev.heyari.ari.models.ModelUpdateWorker
import dev.heyari.ari.notifications.NotificationChannels
import dev.heyari.ari.skills.SkillUpdateWorker
import dev.heyari.ari.stt.SttModelLoader
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import dev.heyari.ari.actions.InstalledAppsReceiver
import dev.heyari.ari.di.EngineHolder
import javax.inject.Inject

@HiltAndroidApp
class AriApplication : Application(), Configuration.Provider {
    @Inject lateinit var workerFactory: HiltWorkerFactory
    @Inject lateinit var engineHolder: EngineHolder
    @Inject lateinit var settingsRepository: SettingsRepository
    @Inject lateinit var sttModelLoader: SttModelLoader
    @Inject lateinit var autoUpdatePreferences: AutoUpdatePreferences
    @Inject lateinit var contributionUploader: ContributionUploader
    @Inject lateinit var appLauncher: dev.heyari.ari.actions.AppLauncher
    @Inject lateinit var pairedDevices: dev.heyari.ari.devices.PairedDevices

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder()
            .setWorkerFactory(workerFactory)
            .build()

    /**
     * Whether this is the process the app proper runs in.
     *
     * Android names the main process after the package and every other one
     * after the `android:process` attribute that declared it, so the
     * comparison is the whole test.
     */
    private fun isMainProcess(): Boolean = getProcessName() == packageName

    override fun onCreate() {
        super.onCreate()
        // `:gms` hosts the Play Services work and nothing else, but it is a
        // process of this app so it runs this method too. None of what follows
        // belongs there: it would build a second copy of the engine, load a
        // second STT model, schedule every worker twice, and — worst — open
        // the DataStore a second time. DataStore is single-process by design,
        // and two of them on one file is how settings get corrupted.
        if (!isMainProcess()) {
            Log.i(TAG, "Secondary process ${getProcessName()} — skipping app startup")
            return
        }
        // First thing, before anything else can crash: a handler that outlives
        // the process is no use if it is installed after the failure.
        CrashRecorder.install(this)
        // Kick the engine build on a background thread right away so it's
        // ready before the first interaction — WITHOUT blocking onCreate.
        // Building it on the main thread (the old @Inject AriEngine field
        // did exactly that) is what tripped the startup ANR.
        engineHolder.warmUp()
        // The link to the user's other devices, so they can find this phone.
        pairedDevices.start()
        // Keep the engine's app inventory fresh when apps are added/removed.
        val installedAppsFilter = android.content.IntentFilter().apply {
            addAction(Intent.ACTION_PACKAGE_ADDED)
            addAction(Intent.ACTION_PACKAGE_REMOVED)
            addDataScheme("package")
        }
        androidx.core.content.ContextCompat.registerReceiver(
            this,
            InstalledAppsReceiver(appLauncher) { engineHolder.peek() },
            installedAppsFilter,
            androidx.core.content.ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        // Idempotent — KEEP policy means reinstalls don't reset the schedule.
        SkillUpdateWorker.schedule(this)
        // Only testing builds can file bug reports, so only they have replies to hear about.
        if (BuildConfig.ARI_TESTING) ReportReplyWorker.schedule(this)
        scheduleModelUpdateWorker()
        scheduleContributionWorker()
        NotificationChannels.ensureAll(this)
        eagerLoadActiveSttModel()
        applyPersistedAppLocale()
    }

    /**
     * Mirror the persisted [SettingsRepository.activeLocale] into
     * Android's per-app locale via [LocaleManager] (API 33+).
     * Without this, picking a language in onboarding only flips the
     * engine's view (via `AriFfiLocaleProvider`'s flow subscription)
     * — Android's resource resolution would still pick chrome strings
     * from the system locale, so an Italian user on an English phone
     * would see English UI even though the assistant replies in
     * Italian.
     *
     * No-op on API 29-32 — per-app locale isn't supported. Those
     * users get system-locale chrome but still get the engine's
     * locale-aware behaviour (assistant replies, skill matching,
     * fallback text) because that path goes through SettingsRepository
     * directly, not Android resource resolution.
     *
     * Per-app locale set via LocaleManager is sticky across reboots —
     * Android persists it itself.
     */
    private fun applyPersistedAppLocale() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            return
        }
        scope.launch {
            runCatching {
                val locale = settingsRepository.activeLocale.first()
                val localeManager = getSystemService(LocaleManager::class.java)
                val current = localeManager.applicationLocales
                val currentTag = if (current.isEmpty) "" else current[0].toLanguageTag()
                // No-op when already in sync — setting the same locale
                // triggers an Activity recreate, which would interrupt
                // the user mid-task on every cold start.
                if (currentTag.startsWith(locale)) return@runCatching
                localeManager.applicationLocales = LocaleList.forLanguageTags(locale)
            }.onFailure { Log.w(TAG, "applyPersistedAppLocale failed", it) }
        }
    }

    /**
     * Schedule the model auto-update worker. Reads the user's metered-data
     * preference so the constraint matches their consent. Settings UI calls
     * [ModelUpdateWorker.schedule] with `replace = true` when the toggle is
     * flipped at runtime; this start-up call uses `KEEP` so it doesn't
     * clobber an in-flight reschedule.
     */
    private fun scheduleModelUpdateWorker() {
        scope.launch {
            val allowMetered = autoUpdatePreferences.allowMetered.first()
            val enabled = autoUpdatePreferences.enabled.first()
            if (enabled) {
                ModelUpdateWorker.schedule(this@AriApplication, allowMetered = allowMetered)
            } else {
                ModelUpdateWorker.cancel(this@AriApplication)
            }
        }
    }

    /**
     * Start or stop the recording-contribution sweep to match what the user
     * has agreed to share. Done on every cold start rather than only when a
     * toggle moves, so an install that opted in months ago keeps contributing
     * and one that has since opted out stops holding a schedule.
     */
    private fun scheduleContributionWorker() {
        scope.launch {
            runCatching { contributionUploader.syncSchedule() }
                .onFailure { Log.w(TAG, "contribution schedule sync failed", it) }
        }
    }

    /**
     * Start loading the user's active STT model as early as possible so a
     * wake fired during the ~3 s warm-up doesn't race an unloaded recogniser.
     * Idempotent (SttModelLoader rides loadModel's lock); fire-and-forget.
     */
    private fun eagerLoadActiveSttModel() {
        scope.launch {
            // Migrate first: an install pointing at a retired model resolves to
            // no model at all, so loading before migrating would warm nothing
            // and report "not installed" for a user who has one available.
            runCatching { sttModelLoader.migrateRetiredModel() }
                .onFailure { Log.w(TAG, "retired STT model migration failed", it) }
            runCatching { sttModelLoader.ensureLoaded() }
                .onFailure { Log.w(TAG, "eager STT model load failed", it) }
        }
    }

    /**
     * Frees the on-device model's memory when Android asks Ari to shrink,
     * keeping the assistant set so the next question loads it again.
     *
     * Only from `TRIM_MEMORY_BACKGROUND` up. Android 14 and later no longer
     * send the "running low" levels, and `TRIM_MEMORY_UI_HIDDEN` (20) only
     * means Ari's screen closed. This used to test `>= RUNNING_LOW` (10),
     * which UI_HIDDEN passes, and remove the model outright: leaving Ari's
     * screen switched the on-device assistant off until Ari restarted
     * (ari-android#42). The engine already drops an idle model after a
     * minute, so nothing is lost by ignoring UI_HIDDEN.
     */
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level < ComponentCallbacks2.TRIM_MEMORY_BACKGROUND) return
        // A null peek means no engine yet, so no model to free, and building
        // one here would be the opposite of what Android asked for. Off the
        // main thread: releasing waits for an answer in progress to finish.
        val engine = engineHolder.peek() ?: return
        scope.launch {
            Log.i(TAG, "Memory pressure (level=$level), freeing the on-device model")
            engine.releaseLlmMemory()
        }
    }

    private companion object {
        const val TAG = "AriApplication"
    }
}
