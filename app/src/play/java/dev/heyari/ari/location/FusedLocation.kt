package dev.heyari.ari.location

import android.annotation.SuppressLint
import android.content.Context
import android.util.Log
import com.google.android.gms.common.ConnectionResult
import com.google.android.gms.common.GoogleApiAvailability
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.google.android.gms.tasks.CancellationTokenSource
import com.google.android.gms.tasks.Tasks
import dev.heyari.ari.listening.playServicesAreSandboxed
import java.util.concurrent.TimeUnit

/**
 * Play Services' fused location, for [LocationProvider]. The F-Droid build has
 * a stand-in of the same shape that is never available.
 */
internal class FusedLocation(private val context: Context) {
    private val client by lazy { LocationServices.getFusedLocationProviderClient(context) }

    /**
     * Whether to ask Play Services for the fix, rather than the platform.
     *
     * Two reasons to say no where Play Services is sandboxed, and either would
     * be enough on its own. The first is quality: a sandboxed GmsCore cut off
     * from Google's backend drops to cell-tower grade, around 300m, while the
     * OS's own network provider hands over 10m for free. The second is that
     * touching Play Services from this process acquires gmscompat's
     * RpcProvider, and that is what gets the microphone killed nightly. The
     * fences run in `:gms` for that reason; this class stays out of it.
     *
     * Checked by package rather than through GoogleApiAvailability, because
     * asking the Play Services client library whether Play Services is there
     * is itself a way of touching it.
     */
    fun available(): Boolean {
        if (playServicesAreSandboxed(context)) return false
        return GoogleApiAvailability.getInstance()
            .isGooglePlayServicesAvailable(context) == ConnectionResult.SUCCESS
    }

    /** The fused last-known fix, or null. */
    @SuppressLint("MissingPermission") // gated on hasCoarsePermission() in LocationProvider.current()
    fun lastKnown(): LocationLogic.Fix? =
        runCatching { Tasks.await(client.lastLocation, 2, TimeUnit.SECONDS) }
            .onFailure { e -> Log.w(TAG, "fused last-known lookup failed", e) }
            .getOrNull()
            ?.toFix()

    @SuppressLint("MissingPermission") // gated on hasCoarsePermission() in LocationProvider.current()
    fun activeFix(timeoutMs: Long): LocationLogic.Fix? {
        val cts = CancellationTokenSource()
        val task = client.getCurrentLocation(Priority.PRIORITY_BALANCED_POWER_ACCURACY, cts.token)
        return runCatching { Tasks.await(task, timeoutMs, TimeUnit.MILLISECONDS) }
            .onFailure { e ->
                Log.w(TAG, "fused active fix failed", e)
                cts.cancel()
            }
            .getOrNull()
            ?.toFix()
    }

    private companion object {
        const val TAG = "FusedLocation"
    }
}
