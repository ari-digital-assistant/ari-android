package dev.heyari.ari.actions

import android.app.AlarmManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import android.util.Log
import androidx.core.net.toUri
import dagger.hilt.android.AndroidEntryPoint
import dev.heyari.ari.data.card.CardStateRepository
import dev.heyari.ari.listening.ScheduleAlarms
import kotlinx.coroutines.runBlocking
import javax.inject.Inject

/**
 * Whether Android lets Ari set exact alarms: "Alarms & reminders" in the
 * system's special app access, off until the user turns it on. Also true while
 * Ari is exempt from battery optimisation, which carries the same right.
 */
fun canSetExactAlarms(context: Context): Boolean =
    Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
        context.getSystemService(AlarmManager::class.java).canScheduleExactAlarms()

/** Opens Ari's own "Alarms & reminders" page in Android's settings. */
fun openExactAlarmSettings(context: Context) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
    val intent = Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, "package:${context.packageName}".toUri())
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    runCatching { context.startActivity(intent) }
        .onFailure { Log.w("ExactAlarms", "couldn't open the alarms and reminders page", it) }
}

/**
 * Sets what's still to come again as exact alarms: once the user allows them,
 * as anything set before is inexact, and after an app update, as Android drops
 * exact alarms set by a version that didn't have to ask.
 */
@AndroidEntryPoint
class ExactAlarmsAllowedReceiver : BroadcastReceiver() {

    @Inject lateinit var cards: CardStateRepository
    @Inject lateinit var cardAlarms: CardAlarmScheduler
    @Inject lateinit var scheduleAlarms: ScheduleAlarms

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != AlarmManager.ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED &&
            intent.action != Intent.ACTION_MY_PACKAGE_REPLACED
        ) {
            return
        }
        runBlocking { cards.awaitReady() }
        val now = System.currentTimeMillis()
        // Not the ones already due: they're ringing, and would ring twice.
        cards.state.value
            .filter { (it.countdownToTsMs ?: 0) > now }
            .forEach(cardAlarms::schedule)
        scheduleAlarms.onBoundaryReached()
    }
}
