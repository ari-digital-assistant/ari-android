package dev.heyari.ari.updates

import dev.heyari.ari.models.ModelManifest
import dev.heyari.ari.models.ModelTarget
import dev.heyari.ari.models.ModelUpdate
import dev.heyari.ari.R
import dev.heyari.ari.stt.SttModel
import dev.heyari.ari.stt.SttModelNames
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Unit tests for the encode/decode round-trip used by [UpdatesRepository] to
 * persist pending updates in DataStore.
 *
 * The encoding is hand-rolled (NSV with Unicode SOH/STX separators) so we
 * lock in the contract: round-trip preserves every field.
 */
class UpdatesRepositoryCodecTest {

    /** Kroko as the engine's catalog has it; JVM tests can't call the engine. */
    private val kroko = SttModel(
        id = "kroko-2025-08-06",
        displayNameRes = R.string.model_stt_kroko_name,
        descriptionRes = R.string.model_stt_kroko_desc,
        totalBytes = 71_500_000L,
        encoderFile = "encoder.onnx",
        decoderFile = "decoder.onnx",
        joinerFile = "joiner.onnx",
        tokensFile = "tokens.txt",
        baseUrl = "https://huggingface.co/csukuangfj/sherpa-onnx-streaming-zipformer-en-kroko-2025-08-06/resolve/main",
        modelType = "zipformer2",
        manifestUrl = "https://github.com/ari-digital-assistant/ari-tools/releases/download/stt-kroko-latest/manifest.json",
    )

    private val a = PendingUpdateSummary(
        id = "dev.heyari.timer",
        displayName = "Timer",
        installedVersion = "1.2.0",
        availableVersion = "1.3.0",
    )
    private val b = PendingUpdateSummary(
        id = "dev.heyari.weather",
        displayName = "Weather",
        installedVersion = "0.9.0",
        availableVersion = "1.0.0",
    )

    @Test
    fun `encode then decode preserves all fields`() {
        val encoded = UpdatesRepository.encode(listOf(a, b))
        val decoded = UpdatesRepository.decode(encoded)
        assertEquals(listOf(a, b), decoded)
    }

    @Test
    fun `decode of empty payload returns empty list`() {
        assertEquals(emptyList<PendingUpdateSummary>(), UpdatesRepository.decode(null))
        assertEquals(emptyList<PendingUpdateSummary>(), UpdatesRepository.decode(""))
    }

    @Test
    fun `decode tolerates malformed rows by skipping them`() {
        // If a future version persists an extra field, older builds should
        // skip the unparseable row rather than crashing or leaking a
        // partial summary.
        val good = UpdatesRepository.encode(listOf(a))
        val malformed = good + "not-a-valid-row"
        val decoded = UpdatesRepository.decode(malformed)
        assertEquals(listOf(a), decoded)
        assertTrue(decoded.isNotEmpty())
        assertFalse(decoded.any { it.id == "not-a-valid-row" })
    }

    @Test
    fun `model summaries resolve the display name through the caller's resolver`() {
        // PendingUpdateSummary.displayName stays a String because it is
        // persisted and shared with skill updates, whose names come from the
        // FFI at runtime and are not resources. So the model path has to be
        // handed a resolver — if it ever went back to reading a literal off
        // the target, the name would stop translating and this would catch it.
        val update = ModelUpdate(
            target = ModelTarget.Stt(kroko),
            installedVersion = "1",
            manifest = ModelManifest(version = "2", releasedAt = null, files = emptyList()),
        )
        val summaries = UpdatesRepository.summariesFromModelUpdates(listOf(update)) { res ->
            assertEquals(R.string.model_stt_kroko_name, res)
            "resolved-by-caller"
        }
        assertEquals(1, summaries.size)
        assertEquals("resolved-by-caller", summaries[0].displayName)
        assertEquals(kroko.id, summaries[0].id)
        assertEquals("1", summaries[0].installedVersion)
        assertEquals("2", summaries[0].availableVersion)
    }

    @Test
    fun `display names resolve from the stable key, not a persisted resource id`() {
        // Resource ids move between builds, so persisting one would silently
        // point at a different string after an app update. Keys are ours and
        // stable, which is why the summaries store the key.
        assertEquals(
            SttModelNames.displayNameRes(kroko.id),
            ModelTarget.displayNameResFor(kroko.id),
        )
        assertEquals(R.string.model_stt_kroko_name, ModelTarget.displayNameResFor(kroko.id))
        assertEquals(R.string.model_llm_small_name, ModelTarget.displayNameResFor("gemma3-1b-q4"))
    }

    @Test
    fun `a retired model's key resolves to null so the caller can fall back`() {
        // A summary persisted before Nemotron was retired names something this
        // build cannot resolve. Null is the signal to use the stored text; a
        // crash or a blank name would both be worse.
        assertNull(ModelTarget.displayNameResFor("nemotron-0.6b-int8-2026-01-14"))
        assertNull(ModelTarget.displayNameResFor("not-a-model"))
    }
}
