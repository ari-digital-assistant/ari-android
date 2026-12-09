package dev.heyari.ari.devices

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.text.format.DateFormat
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.getSystemService
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.heyari.ari.MainActivity
import dev.heyari.ari.R
import dev.heyari.ari.actions.PresentationCoordinator
import dev.heyari.ari.actions.PresentationEnvelope
import dev.heyari.ari.data.conversation.ConversationLogRepository
import dev.heyari.ari.model.Attachment
import dev.heyari.ari.model.Message
import java.util.Date
import javax.inject.Inject
import javax.inject.Singleton
import org.json.JSONObject
import uniffi.ari_ffi.FfiStandbyItem

/**
 * Alarms and timers a paired computer had on standby here, now this phone's
 * to ring: the computer went to sleep, went out of touch, or asked the phone
 * to ring one. Each item's envelope is applied as if its skill had sent it
 * (the engine has already let the phone's own copy of the skill take a timer
 * over where it could), its card joins the chat under a note saying where it
 * came from, and a notification says they moved.
 */
@Singleton
class MovedHere @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val presentation: PresentationCoordinator,
    private val log: ConversationLogRepository,
) {
    /** Computer [from] handed over [items]. */
    fun takeOver(from: String, items: List<FfiStandbyItem>) {
        if (items.isEmpty()) return
        val cards = items.flatMap { item ->
            val envelope = runCatching { JSONObject(item.envelope) }.getOrNull()
                ?.let { PresentationEnvelope.parse(it, item.skill) }
            if (envelope == null) {
                Log.w(TAG, "an item from $from with an envelope the engine won't read: ${item.id}")
                emptyList()
            } else {
                presentation.apply(envelope).filterIsInstance<Attachment.Card>()
            }
        }
        val lines = items.map(::describe)
        log.append(Message(text = context.getString(R.string.devices_moved_note, from), isFromUser = false, isNote = true))
        log.append(Message(text = lines.joinToString("\n"), isFromUser = false, attachments = cards))
        notify(from, lines)
    }

    /** "Pasta timer, ends 12:40", "Alarm, 7:00". */
    private fun describe(item: FfiStandbyItem): String {
        val time = DateFormat.getTimeFormat(context).format(Date(item.due))
        val line = if (item.alarm) R.string.devices_moved_alarm else R.string.devices_moved_timer
        return context.getString(line, item.title, time)
    }

    private fun notify(from: String, lines: List<String>) {
        val manager = context.getSystemService<NotificationManager>() ?: return
        if (manager.getNotificationChannel(CHANNEL_ID) == null) {
            manager.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_ID,
                    context.getString(R.string.notif_channel_moved_name),
                    NotificationManager.IMPORTANCE_DEFAULT,
                ).apply { description = context.getString(R.string.notif_channel_moved_description) },
            )
        }
        val open = PendingIntent.getActivity(
            context,
            REQUEST_OPEN_CHAT,
            Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra(HandedConversations.EXTRA_OPEN_CHAT, true)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val body = lines.joinToString("\n")
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_ari_symbolic)
            .setContentTitle(context.getString(R.string.devices_moved_note, from))
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        manager.notify(NOTIFICATION_ID, notification)
    }

    private companion object {
        const val TAG = "MovedHere"
        const val CHANNEL_ID = "moved"
        const val NOTIFICATION_ID = 0x5CE8
        const val REQUEST_OPEN_CHAT = 0x5CE9
    }
}
