package dev.heyari.ari.models

import android.util.Log
import uniffi.ari_ffi.FfiInstalledFile
import uniffi.ari_ffi.installedModelRecord
import uniffi.ari_ffi.installedModelVersion
import java.io.File
import java.io.IOException
import java.security.MessageDigest

/**
 * Per-model `version.json` sidecar living next to the model file(s). What
 * it says is the engine's (`ari_core::model_updates`); this keeps it on disk.
 *
 * Existing installs without a sidecar read as [UNKNOWN_VERSION], which the
 * auto-update checker treats as "always stale" so the next scheduled check
 * offers a one-time re-download to bring the user onto the manifest-tracked
 * path. This is a deliberate, observable migration step: silent best-effort
 * version inference would be worse.
 */
object InstalledModelMetadata {
    private const val SIDECAR_FILENAME = "version.json"
    private const val TAG = "InstalledModelMetadata"

    val UNKNOWN_VERSION: String by lazy { installedModelVersion(null) }

    /** The version in [modelDir]'s sidecar; missing or corrupt reads as [UNKNOWN_VERSION]. */
    fun readVersion(modelDir: File): String {
        val sidecar = File(modelDir, SIDECAR_FILENAME)
        if (!sidecar.isFile) return UNKNOWN_VERSION
        return try {
            installedModelVersion(sidecar.readText())
        } catch (e: IOException) {
            Log.w(TAG, "failed to read sidecar at ${sidecar.absolutePath}", e)
            UNKNOWN_VERSION
        }
    }

    /** Write the sidecar for the [files] installed at [version]. */
    fun write(modelDir: File, version: String, files: List<FfiInstalledFile>) {
        File(modelDir, SIDECAR_FILENAME).writeText(installedModelRecord(version, files))
    }

    /**
     * Hex-lowercase SHA-256 of [file]. Streams in 64 KiB chunks so multi-GB
     * GGUFs don't blow the heap. Throws on I/O error — callers should
     * treat any throw as "verification failed" and delete the file.
     */
    fun sha256Hex(file: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buf = ByteArray(64 * 1024)
            while (true) {
                val n = input.read(buf)
                if (n <= 0) break
                md.update(buf, 0, n)
            }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }
}
