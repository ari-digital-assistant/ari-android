package dev.heyari.ari.listening

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.util.Log
import com.google.android.gms.common.ConnectionResult
import com.google.android.gms.common.GoogleApiAvailability
import com.google.android.gms.location.Geofence
import com.google.android.gms.location.GeofencingEvent
import com.google.android.gms.location.GeofencingRequest
import com.google.android.gms.location.LocationServices

/**
 * Play Services geofencing, for [PlaceGeofences]. The F-Droid build has a
 * stand-in of the same shape that is never available.
 */
internal class PlayFences(private val context: Context) {
    private val client by lazy { LocationServices.getGeofencingClient(context) }

    fun available(): Boolean =
        GoogleApiAvailability.getInstance().isGooglePlayServicesAvailable(context) ==
            ConnectionResult.SUCCESS

    @SuppressLint("MissingPermission") // gated on hasPermissions() in PlaceGeofences.arm()
    fun add(places: List<ListeningPlace>, responsivenessMs: Int, transitions: PendingIntent) {
        val fences = places.map { place ->
            Geofence.Builder()
                .setRequestId(place.id)
                .setCircularRegion(place.latitude, place.longitude, place.radiusMetres)
                .setExpirationDuration(Geofence.NEVER_EXPIRE)
                .setTransitionTypes(Geofence.GEOFENCE_TRANSITION_ENTER or Geofence.GEOFENCE_TRANSITION_EXIT)
                // The docs are explicit that a larger responsiveness saves
                // significant power, and against a listening window measured
                // in hours it costs nothing.
                .setNotificationResponsiveness(responsivenessMs)
                .build()
        }

        val request = GeofencingRequest.Builder()
            // Report immediately if we're already standing inside one, rather
            // than waiting for the user to walk out and back in again.
            .setInitialTrigger(GeofencingRequest.INITIAL_TRIGGER_ENTER)
            .addGeofences(fences)
            .build()

        client.addGeofences(request, transitions)
            .addOnFailureListener { Log.w(TAG, "Failed to register geofences", it) }
    }

    fun remove(transitions: PendingIntent) {
        client.removeGeofences(transitions)
            .addOnFailureListener { Log.w(TAG, "Failed to remove geofences", it) }
    }

    companion object {
        private const val TAG = "PlayFences"

        /** The crossing Play Services delivered in [intent], or null if there isn't one. */
        fun crossing(intent: Intent): FenceCrossing? {
            val event = GeofencingEvent.fromIntent(intent) ?: return null
            if (event.hasError()) {
                Log.w(TAG, "Geofence event error code ${event.errorCode}")
                return null
            }
            val ids = event.triggeringGeofences?.map { it.requestId }?.toSet() ?: return null
            return when (event.geofenceTransition) {
                Geofence.GEOFENCE_TRANSITION_ENTER -> FenceCrossing(ids, entered = true)
                Geofence.GEOFENCE_TRANSITION_EXIT -> FenceCrossing(ids, entered = false)
                else -> {
                    Log.w(TAG, "Ignoring geofence transition ${event.geofenceTransition}")
                    null
                }
            }
        }
    }
}
