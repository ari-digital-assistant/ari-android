package dev.heyari.ari.location

import android.content.Context

/**
 * The F-Droid build carries no Play Services, so fused location is never
 * available and [LocationProvider] asks the platform instead.
 */
@Suppress("UNUSED_PARAMETER")
internal class FusedLocation(context: Context) {
    fun available(): Boolean = false

    fun lastKnown(): LocationLogic.Fix? = null

    fun activeFix(timeoutMs: Long): LocationLogic.Fix? = null
}
