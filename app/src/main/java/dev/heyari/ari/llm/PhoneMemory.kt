package dev.heyari.ari.llm

import uniffi.ari_ffi.FfiMemoryFit
import uniffi.ari_ffi.phoneMemoryFit
import uniffi.ari_ffi.phoneMemoryGb
import uniffi.ari_ffi.phoneMemoryMinimumGb
import uniffi.ari_ffi.phoneRecommendedModel

/** How an on-device model suits the phone's memory (ari-android#42). */
enum class MemoryFit { Fits, Tight, TooBig }

/**
 * Grades on-device models against the phone's memory. The engine decides
 * (`ari_core::model_memory`, with its tests); this only reads Android's
 * figures in and the engine's answers out.
 */
object PhoneMemory {
    /** The memory the phone was sold with, from `ActivityManager.MemoryInfo.totalMem`. */
    fun soldGb(totalBytes: Long): Int? = phoneMemoryGb(totalBytes)?.toInt()

    fun fit(model: LlmModel, phoneGb: Int): MemoryFit =
        when (phoneMemoryFit(model.id, phoneGb.toUInt())) {
            FfiMemoryFit.FITS -> MemoryFit.Fits
            FfiMemoryFit.TIGHT -> MemoryFit.Tight
            FfiMemoryFit.TOO_BIG, null -> MemoryFit.TooBig
        }

    /** The smallest phone, in GB, that [model] isn't too big for. */
    fun minimumGb(model: LlmModel): Int = phoneMemoryMinimumGb(model.id)?.toInt() ?: 0

    /** The most capable of [models] that fits comfortably, or null when none does. */
    fun recommended(models: List<LlmModel>, phoneGb: Int): LlmModel? =
        phoneRecommendedModel(phoneGb.toUInt())?.let { id -> models.firstOrNull { it.id == id } }
}
