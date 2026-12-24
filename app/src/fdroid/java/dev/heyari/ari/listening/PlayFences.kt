package dev.heyari.ari.listening

import android.app.PendingIntent
import android.content.Context
import android.content.Intent

/**
 * The F-Droid build carries no Play Services, so these fences are never
 * available and [PlaceGeofences] watches network location instead.
 */
@Suppress("UNUSED_PARAMETER")
internal class PlayFences(context: Context) {
    fun available(): Boolean = false

    fun add(places: List<ListeningPlace>, responsivenessMs: Int, transitions: PendingIntent) = Unit

    fun remove(transitions: PendingIntent) = Unit

    companion object {
        fun crossing(intent: Intent): FenceCrossing? = null
    }
}
