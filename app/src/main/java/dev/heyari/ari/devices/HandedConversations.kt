package dev.heyari.ari.devices

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.provider.Settings
import androidx.core.app.NotificationCompat
import androidx.core.content.getSystemService
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.heyari.ari.MainActivity
import dev.heyari.ari.R
import dev.heyari.ari.data.conversation.ConversationLapseWatcher
import dev.heyari.ari.data.conversation.ConversationLogRepository
import dev.heyari.ari.di.EngineHolder
import dev.heyari.ari.model.Message
import dev.heyari.ari.voice.VoiceSession
import javax.inject.Inject
import javax.inject.Singleton
import uniffi.ari_ffi.FfiExchange

/**
 * Conversations the user's other devices hand to this phone ("continue this
 * on my phone"). The engine already remembers each one; this adds it to the
 * end of the chat, under a note saying where it came from, then opens the
 * chat if the phone is in use, or else posts a notification that opens it.
 */
@Singleton
class HandedConversations @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val log: ConversationLogRepository,
    private val engineHolder: EngineHolder,
    private val lapseWatcher: ConversationLapseWatcher,
) {
    /** Device [from] handed over [exchanges], oldest first. */
    fun show(from: String, exchanges: List<FfiExchange>) {
        log.append(
            Message(text = context.getString(R.string.devices_handed_note, from), isFromUser = false, isNote = true),
        )
        for (exchange in exchanges) {
            log.append(Message(text = exchange.user, isFromUser = true))
            log.append(Message(text = exchange.answer, markdown = exchange.markdown, isFromUser = false))
        }
        // Ari remembers it from now, as after a turn, so the chat says when it's forgotten.
        engineHolder.peek()?.let { lapseWatcher.turnFinished(it::conversationMemory) }

        // From the background, Android starts the activity only with
        // SYSTEM_ALERT_WINDOW, as for the voice overlay, and without it drops
        // the start without a word: the notification is the way in then.
        if (VoiceSession.inUse(context) && Settings.canDrawOverlays(context)) {
            context.startActivity(openChat().addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } else {
            notify(from)
        }
    }

    private fun notify(from: String) {
        val manager = context.getSystemService<NotificationManager>() ?: return
        if (manager.getNotificationChannel(CHANNEL_ID) == null) {
            manager.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_ID,
                    context.getString(R.string.notif_channel_handoff_name),
                    NotificationManager.IMPORTANCE_DEFAULT,
                ).apply { description = context.getString(R.string.notif_channel_handoff_description) },
            )
        }
        val open = PendingIntent.getActivity(
            context,
            REQUEST_OPEN_CHAT,
            openChat(),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_ari_symbolic)
            .setContentTitle(context.getString(R.string.devices_handed_title, from))
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        manager.notify(NOTIFICATION_ID, notification)
    }

    private fun openChat() = Intent(context, MainActivity::class.java).apply {
        flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        putExtra(EXTRA_OPEN_CHAT, true)
    }

    companion object {
        const val EXTRA_OPEN_CHAT = "dev.heyari.ari.extra.OPEN_CHAT"
        private const val CHANNEL_ID = "handoff"
        private const val NOTIFICATION_ID = 0x5CE6
        private const val REQUEST_OPEN_CHAT = 0x5CE7
    }
}
