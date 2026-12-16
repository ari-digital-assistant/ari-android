package dev.heyari.ari.llm

import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * [LlmDownloadManager.modelFileIn]: a tier's own file, or the GGUF it had
 * before ari-android#52, which stands in until that file arrives.
 */
class LlmModelFileTest {

    @get:Rule
    val tmp = TemporaryFolder()

    // Medium's files (`ari_core::llm_models`): JVM tests can't load the engine.
    private val model = LlmModel(
        id = "gemma4-e2b-q4", displayNameRes = 0, totalBytes = 0, installedBytes = 0, runtimeBytes = 0,
        fileName = "gemma-4-E2B-it.litertlm", downloadUrl = "", size = LlmSize.Medium, speed = 0, accuracy = 0,
        legacyFileName = "gemma-4-E2B-it-Q4_K_M.gguf",
    )

    private fun dir(vararg files: String): File =
        tmp.newFolder().also { dir -> files.forEach { File(dir, it).writeText("x") } }

    @Test
    fun theTiersOwnFileWins() {
        val dir = dir(model.fileName, model.legacyFileName!!)
        assertEquals(File(dir, "gemma-4-E2B-it.litertlm"), LlmDownloadManager.modelFileIn(dir, model))
    }

    @Test
    fun theLegacyGgufStandsInUntilItsReplacementArrives() {
        val dir = dir(model.legacyFileName!!)
        assertEquals(File(dir, "gemma-4-E2B-it-Q4_K_M.gguf"), LlmDownloadManager.modelFileIn(dir, model))
    }

    @Test
    fun withNeitherItIsTheTiersOwnFileThatIsMissing() {
        val dir = dir()
        val file = LlmDownloadManager.modelFileIn(dir, model)
        assertEquals(File(dir, "gemma-4-E2B-it.litertlm"), file)
        assertEquals(false, file.isFile)
    }

    @Test
    fun aPartialDownloadIsNotTheTiersFile() {
        val dir = dir("${model.fileName}.e79a6c3fc0fd.part", model.legacyFileName!!)
        assertEquals(File(dir, "gemma-4-E2B-it-Q4_K_M.gguf"), LlmDownloadManager.modelFileIn(dir, model))
    }
}
