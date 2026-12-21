package dev.heyari.ari.data

import uniffi.ari_ffi.FfiBackupException
import uniffi.ari_ffi.FfiBackupOrigin
import uniffi.ari_ffi.FfiBackupSetting
import uniffi.ari_ffi.FfiSettingsBackup
import uniffi.ari_ffi.FfiSkillSettingName
import uniffi.ari_ffi.FfiSkillSettingValue
import uniffi.ari_ffi.settingsBackupEncode
import uniffi.ari_ffi.settingsBackupKeepsUnlisted
import uniffi.ari_ffi.settingsBackupParse
import uniffi.ari_ffi.settingsBackupSkillChanges
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.util.Log
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.heyari.ari.MainActivity
import dev.heyari.ari.di.EngineModule
import dev.heyari.ari.llm.LlmDownloadManager
import dev.heyari.ari.llm.LlmModelRegistry
import dev.heyari.ari.models.ModelUpdateWorker
import dev.heyari.ari.stt.ModelDownloadManager
import dev.heyari.ari.stt.SttMode
import dev.heyari.ari.stt.SttModelRegistry
import dev.heyari.ari.wakeword.WakeWordService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import uniffi.ari_ffi.SkillRegistry
import javax.inject.Inject
import javax.inject.Singleton

private const val TAG = "SettingsTransfer"

/** What an import did, or why it couldn't. */
sealed interface ImportOutcome {
    /**
     * Settings are in place. [failedSkills] are the ids that would not
     * install; [downloads] are the display-name string resources of the models
     * now downloading in the background.
     */
    data class Imported(
        val failedSkills: List<String>,
        val downloads: List<Int>,
    ) : ImportOutcome

    data object NotAnExport : ImportOutcome, ParsedExport

    /** Written by a later Ari, in a format this one doesn't know. */
    data object FromNewerAri : ImportOutcome, ParsedExport
}

sealed interface ParsedExport

/**
 * A settings export. [settings] maps stored names to String or Boolean values,
 * see [SettingsRepository.exportedSettings]. The auto-update choices are null
 * when the file leaves them out.
 */
data class SettingsExport(
    val settings: Map<String, Any>,
    val autoUpdate: Boolean?,
    val autoUpdateOnMetered: Boolean?,
    val skills: List<String>,
) : ParsedExport

// The format is the engine's (`ari_core::settings_backup`, with its tests),
// so a computer's backup loads here and the other way round.
internal fun encodeExport(export: SettingsExport): String = settingsBackupEncode(export.toFfi())

private fun SettingsExport.toFfi() = FfiSettingsBackup(
    settings = settings.mapNotNull { (name, value) ->
        when (value) {
            is String -> name to FfiBackupSetting.Text(value)
            is Boolean -> name to FfiBackupSetting.Switch(value)
            else -> null
        }
    }.toMap(),
    autoUpdate = autoUpdate,
    autoUpdateOnMetered = autoUpdateOnMetered,
    skills = skills,
)

internal fun parseExport(text: String): ParsedExport {
    val backup = try {
        settingsBackupParse(text)
    } catch (e: FfiBackupException.NotAnExport) {
        return ImportOutcome.NotAnExport
    } catch (e: FfiBackupException.FromNewerAri) {
        return ImportOutcome.FromNewerAri
    }
    return SettingsExport(
        settings = backup.settings.mapValues { (_, value) ->
            when (value) {
                is FfiBackupSetting.Text -> value.value
                is FfiBackupSetting.Switch -> value.value
            }
        },
        autoUpdate = backup.autoUpdate,
        autoUpdateOnMetered = backup.autoUpdateOnMetered,
        skills = backup.skills,
    )
}

/**
 * Writes the user's settings and installed skills to a JSON export, and puts
 * them back from one. API keys and sign-ins never go in the file, and neither
 * does anything that belongs to this phone; see [SettingsRepository.exportedSettings].
 */
@Singleton
class SettingsTransfer @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val settingsRepository: SettingsRepository,
    private val autoUpdatePreferences: AutoUpdatePreferences,
    private val skillRegistry: SkillRegistry,
    private val sttDownloads: ModelDownloadManager,
    private val llmDownloads: LlmDownloadManager,
) {
    suspend fun export(): String = withContext(Dispatchers.IO) {
        val skills = skillRegistry.listInstalled().map { it.id }
        encodeExport(
            SettingsExport(
                settings = settingsRepository.exportedSettings(secretFields(skills)),
                autoUpdate = autoUpdatePreferences.enabled.first(),
                autoUpdateOnMetered = autoUpdatePreferences.allowMetered.first(),
                skills = skills,
            ),
        )
    }

    /**
     * Install the file's skills, replace the settings, and start downloading
     * the models they use. Ari needs a [restartAri] afterwards: the engine and
     * the listening service read much of this once, at start.
     *
     * Skills go first because the settings name them (the active assistant,
     * each skill's settings). One that fails to install doesn't stop the rest:
     * the settings still go in, and the outcome says which to retry.
     */
    suspend fun import(text: String): ImportOutcome = withContext(Dispatchers.IO) {
        val export = when (val parsed = parseExport(text)) {
            is SettingsExport -> parsed
            is ImportOutcome.NotAnExport -> return@withContext parsed
            is ImportOutcome.FromNewerAri -> return@withContext parsed
        }

        val installed = skillRegistry.listInstalled().mapTo(HashSet()) { it.id }
        val failedSkills = export.skills.filter { it !in installed }.filter { id ->
            runCatching { skillRegistry.installSkillById(id) }
                .onFailure { Log.w(TAG, "could not install $id", it) }
                .isFailure
        }

        // The engine decides the skills' settings: a skill the file lists is
        // set as the file has it, and a computer's file leaves this phone's own
        // calendars and task lists alone.
        val secrets = secretFields(export.skills)
        val current = settingsRepository.allAssistantConfigEntries()
            .filter { (it.skillId to it.key) !in secrets }
            .map { FfiSkillSettingValue(skillId = it.skillId, key = it.key, value = it.value) }
        val backup = export.toFfi()
        val skillChanges = settingsBackupSkillChanges(
            backup,
            current,
            ownFields(export.skills),
            FfiBackupOrigin.PHONE,
        )
        // A computer's file hasn't the settings only a phone has, such as the
        // listening modes and the voice: the engine says to keep them.
        settingsRepository.replaceExportedSettings(
            export.settings,
            skillChanges,
            keepUnlisted = settingsBackupKeepsUnlisted(backup, FfiBackupOrigin.PHONE),
        )
        export.autoUpdate?.let { autoUpdatePreferences.setEnabled(it) }
        export.autoUpdateOnMetered?.let { autoUpdatePreferences.setAllowMetered(it) }
        // A cold start only schedules the update check when none is pending,
        // so a changed metered choice would never reach its network constraint.
        if (autoUpdatePreferences.enabled.first()) {
            ModelUpdateWorker.schedule(
                context,
                allowMetered = autoUpdatePreferences.allowMetered.first(),
                replace = true,
            )
        }

        ImportOutcome.Imported(failedSkills = failedSkills, downloads = startModelDownloads())
    }

    /**
     * Skill settings typed as secrets, as (skillId, key). A skill whose schema
     * can't be read has all of its settings counted, since nothing says which
     * of them are secret.
     */
    private suspend fun secretFields(skills: List<String>): Set<Pair<String, String>> {
        val locale = settingsRepository.activeLocale.first()
        val allConfig = settingsRepository.allAssistantConfigEntries()
        return skills.flatMapTo(HashSet()) { id ->
            runCatching { skillRegistry.getSkillSettings(id, locale) }.fold(
                onSuccess = { fields -> fields.filter { it.fieldType == "secret" }.map { id to it.key } },
                onFailure = { e ->
                    Log.w(TAG, "no settings schema for $id; leaving its settings out", e)
                    allConfig.filter { it.skillId == id }.map { id to it.key }
                },
            )
        }
    }

    /**
     * Skill settings that name something on this phone, a calendar or a task
     * list, as (skillId, key). A skill whose schema can't be read has none.
     */
    private suspend fun ownFields(skills: List<String>): List<FfiSkillSettingName> {
        val locale = settingsRepository.activeLocale.first()
        return skills.flatMap { id ->
            runCatching { skillRegistry.getSkillSettings(id, locale) }.getOrDefault(emptyList())
                .filter { it.fieldType == "device_calendar" || it.fieldType == "device_task_list" }
                .map { FfiSkillSettingName(skillId = id, key = it.key) }
        }
    }

    /**
     * Start the downloads the imported settings need: the on-device speech
     * model when transcription is on-device, the built-in assistant's model
     * when that is the active assistant. Returns their display names.
     */
    private suspend fun startModelDownloads(): List<Int> {
        val started = mutableListOf<Int>()
        if (settingsRepository.sttMode.first() == SttMode.ON_DEVICE) {
            val stt = SttModelRegistry.onDeviceFor(
                settingsRepository.activeLocale.first(),
                SttModelRegistry.byId(settingsRepository.activeSttModelId.first()),
            )
            settingsRepository.setActiveSttModelId(stt.id)
            if (!sttDownloads.isDownloaded(stt)) {
                sttDownloads.download(stt)
                started += stt.displayNameRes
            }
        }
        if (settingsRepository.activeAssistantId.first() == EngineModule.BUILTIN_ASSISTANT_ID) {
            val llm = LlmModelRegistry.byId(settingsRepository.activeLlmModelId.first())
            if (llm != null && !llmDownloads.isDownloaded(llm)) {
                llmDownloads.download(llm)
                started += llm.displayNameRes
            }
        }
        return started
    }
}

/**
 * Relaunch Ari in a fresh process, so everything that reads settings once at
 * start reads the imported ones. Model downloads carry on: WorkManager owns them.
 *
 * The listening service is stopped first. Left running, Android would restart
 * it on its own once the process died, from the background, where a
 * microphone service is refused; the relaunched activity starts it instead.
 */
fun restartAri(context: Context) {
    context.stopService(Intent(context, WakeWordService::class.java))
    context.startActivity(Intent.makeRestartActivityTask(ComponentName(context, MainActivity::class.java)))
    Runtime.getRuntime().exit(0)
}
