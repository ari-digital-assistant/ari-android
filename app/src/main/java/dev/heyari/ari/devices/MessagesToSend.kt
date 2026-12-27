package dev.heyari.ari.devices

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.provider.Settings
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.getSystemService
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.heyari.ari.R
import dev.heyari.ari.actions.MessageAction
import dev.heyari.ari.actions.MessageLauncher
import dev.heyari.ari.actions.MessageLauncher.Plan
import dev.heyari.ari.actions.MessageLauncher.SendResult
import dev.heyari.ari.voice.VoiceSession
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import uniffi.ari_ffi.FfiDraftOutcome

/**
 * Messages the user asked for on a paired computer, which can't text and has
 * none of the messaging apps. A text goes by itself where Ari may send one.
 * Anything else opens in its app if the phone is in use, or else waits
 * behind a notification. The computer says which it was.
 */
@Singleton
class MessagesToSend @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val launcher: MessageLauncher,
) {
    /** Computer [from] asks for [message] to be sent. Blocks while a text goes. */
    fun send(from: String, message: MessageAction): FfiDraftOutcome {
        // From the background, Android starts an activity only with
        // SYSTEM_ALERT_WINDOW, and without it drops the start without a word.
        if (VoiceSession.inUse(context) && Settings.canDrawOverlays(context)) {
            return outcomeOf(launcher.send(message))
        }
        launcher.sendOutright(message)?.let { return outcomeOf(it) }
        return when (val plan = launcher.planFor(message)) {
            is Plan.NotInstalled -> FfiDraftOutcome.NotInstalled(plan.displayName)
            else -> notify(from, message, plan)
        }
    }

    private fun notify(from: String, message: MessageAction, plan: Plan): FfiDraftOutcome {
        val manager = context.getSystemService<NotificationManager>() ?: return FfiDraftOutcome.Failed
        if (manager.getNotificationChannel(CHANNEL_ID) == null) {
            manager.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_ID,
                    context.getString(R.string.notif_channel_messages_name),
                    NotificationManager.IMPORTANCE_DEFAULT,
                ).apply { description = context.getString(R.string.notif_channel_messages_description) },
            )
        }
        if (!NotificationManagerCompat.from(context).areNotificationsEnabled() ||
            manager.getNotificationChannel(CHANNEL_ID).importance == NotificationManager.IMPORTANCE_NONE
        ) {
            return FfiDraftOutcome.Failed
        }
        // Each message has a notification of its own, and an intent of its
        // own: two that differ only in their extras are one to Android.
        val id = UUID.randomUUID().toString()
        val open = PendingIntent.getActivity(
            context,
            REQUEST_OPEN,
            launcher.intentFor(plan, message.text).setIdentifier(id),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val title = message.recipientLabel
            ?.let { context.getString(R.string.devices_message_title, it) }
            ?: context.getString(R.string.devices_message_title_unnamed)
        val app = when (plan) {
            is Plan.Templated -> plan.displayName
            is Plan.Targeted -> plan.displayName
            is Plan.NotInstalled, Plan.Chooser -> null
        }
        val body = if (app != null) {
            context.getString(R.string.devices_message_finish_in, from, app)
        } else {
            context.getString(R.string.devices_message_choose, from)
        }
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_ari_symbolic)
            .setContentTitle(title)
            .setContentText(body)
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        manager.notify(id, NOTIFICATION_ID, notification)
        return FfiDraftOutcome.Waiting
    }

    private fun outcomeOf(result: SendResult): FfiDraftOutcome = when (result) {
        is SendResult.Sent -> FfiDraftOutcome.Sent
        is SendResult.ReadyToSend -> FfiDraftOutcome.Ready(result.serviceName)
        is SendResult.Prepared -> FfiDraftOutcome.Pick(result.serviceName)
        SendResult.PreparedInChooser -> FfiDraftOutcome.Pick(null)
        is SendResult.ServiceNotInstalled -> FfiDraftOutcome.NotInstalled(result.serviceName)
        is SendResult.Failed -> FfiDraftOutcome.Failed
    }

    private companion object {
        const val CHANNEL_ID = "messages"
        const val NOTIFICATION_ID = 0x5CEA
        const val REQUEST_OPEN = 0x5CEB
    }
}
