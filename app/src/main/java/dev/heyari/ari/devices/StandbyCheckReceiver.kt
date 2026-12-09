package dev.heyari.ari.devices

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.core.content.getSystemService
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

/**
 * Wakes the phone a minute before an alarm or timer a computer has on
 * standby here is due, when the engine asks ([PairedDevices]'s
 * `standbyWake`), so it can check the computer still has it in hand and take
 * it over if the computer doesn't answer. One alarm at a time: each check
 * says when the next is.
 */
@AndroidEntryPoint
class StandbyCheckReceiver : BroadcastReceiver() {

    @Inject lateinit var pairedDevices: PairedDevices

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_CHECK) return
        // The check waits on the computer for up to ten seconds.
        val pending = goAsync()
        pairedDevices.checkStandby { pending.finish() }
    }

    companion object {
        const val ACTION_CHECK = "dev.heyari.ari.STANDBY_CHECK"
        private const val TAG = "StandbyCheck"
        private const val REQUEST = 0x5CEA

        /** Wake at [at], ms since 1970, in place of the last; or, with null, don't. */
        fun schedule(context: Context, at: Long?) {
            val alarms = context.getSystemService<AlarmManager>() ?: return
            val check = PendingIntent.getBroadcast(
                context,
                REQUEST,
                Intent(context, StandbyCheckReceiver::class.java).setAction(ACTION_CHECK),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            if (at == null) {
                alarms.cancel(check)
                return
            }
            try {
                alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, check)
            } catch (e: SecurityException) {
                Log.w(TAG, "exact alarm refused, falling back to inexact", e)
                alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, check)
            }
        }
    }
}
