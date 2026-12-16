package dev.heyari.ari.llm

import androidx.annotation.StringRes
import dev.heyari.ari.R
import uniffi.ari_ffi.FfiLlmModel
import uniffi.ari_ffi.llmModels

/**
 * Size classification of an on-device LLM tier. The engine gates Layer C
 * consultation on this — Small is too dim for structured JSON, Medium
 * and Large are eligible. Classifying by size rather than model name
 * means the underlying model can be swapped without reworking the gate.
 */
enum class LlmSize { Small, Medium, Large }

/**
 * A downloadable on-device LLM model: the engine's entry
 * (`ari_core::llm_models`) with the name the app shows for it.
 *
 * Models are downloaded into [filesDir]/models/llm/<id>/ on demand. Each
 * tier is a single `.litertlm` or `.task` file, which the engine runs on
 * LiteRT-LM (ari-android#52). LiteRT-LM keeps a repacked copy of the weights beside it, about as big again, which
 * goes when the tier's directory is deleted.
 */
data class LlmModel(
    val id: String,
    @param:StringRes val displayNameRes: Int,
    val totalBytes: Long,
    /**
     * What the tier takes on the phone once it has loaded: the file plus the
     * weight cache LiteRT-LM writes beside it on the CPU, as measured.
     */
    val installedBytes: Long,
    /**
     * Peak memory while answering, as measured: the weights, which it reads
     * in full for every word, plus its working memory. [PhoneMemory] grades
     * the model against the phone with this.
     */
    val runtimeBytes: Long,
    val fileName: String,
    val downloadUrl: String,
    val size: LlmSize,
    /**
     * Out of 5, against the other tiers: how quickly it answers and how many
     * answers it gets right. The settings screens draw them as bars.
     */
    val speed: Int,
    val accuracy: Int,
    /**
     * Manifest endpoint for this tier. Empty string means "no manifest
     * published yet — fall back to [downloadUrl] with no SHA verify and
     * sidecar version=unknown". Auto-update polls this URL on its 24h
     * cadence.
     */
    val manifestUrl: String = "",
    /**
     * The GGUF an earlier version of Ari downloaded for this tier. Ari can't
     * run it since llama.cpp went, but it keeps the tier counted as
     * installed, so the update check offers the tier's own file, and it goes
     * when that file arrives (ari-android#52). Null for a tier that never
     * had one.
     */
    val legacyFileName: String? = null,
) {
    companion object {
        fun from(model: FfiLlmModel): LlmModel = LlmModel(
            id = model.id,
            displayNameRes = requireNotNull(LlmModelNames.displayNameRes(model.id)) {
                "the engine offers ${model.id}, which the app has no name for"
            },
            totalBytes = model.totalBytes,
            installedBytes = model.installedBytes,
            runtimeBytes = model.runtimeBytes,
            fileName = model.fileName,
            downloadUrl = model.downloadUrl,
            size = when (model.tier) {
                "small" -> LlmSize.Small
                "medium" -> LlmSize.Medium
                "large" -> LlmSize.Large
                else -> error("the engine offers ${model.id} in tier ${model.tier}, which the app doesn't know")
            },
            speed = model.speed.toInt(),
            accuracy = model.accuracy.toInt(),
            manifestUrl = model.manifestUrl,
            legacyFileName = model.legacyFileName,
        )
    }
}

/**
 * What the app calls each model the engine offers. The names are the app's
 * words; the models, their files and their figures are the engine's
 * (`ari_core::llm_models`), which also says where each figure was measured.
 */
object LlmModelNames {
    private val names = mapOf(
        "gemma3-1b-q4" to R.string.model_llm_small_name,
        "gemma4-e2b-q4" to R.string.model_llm_medium_name,
        "gemma4-e4b-q4" to R.string.model_llm_large_name,
    )

    /** Null for a model this build doesn't offer. */
    @StringRes fun displayNameRes(id: String): Int? = names[id]
}

/** The on-device assistant's models, read from the engine, smallest tier first. */
object LlmModelRegistry {
    val NONE_ID = "none"

    val all: List<LlmModel> by lazy { llmModels().map(LlmModel::from) }

    val SMALL: LlmModel get() = all.first { it.size == LlmSize.Small }
    val MEDIUM: LlmModel get() = all.first { it.size == LlmSize.Medium }
    val LARGE: LlmModel get() = all.first { it.size == LlmSize.Large }

    fun byId(id: String?): LlmModel? = all.firstOrNull { it.id == id }
}
