package dev.heyari.ari.wakeword

import org.junit.Assert.assertEquals
import org.junit.Test
import uniffi.ari_ffi.FfiTakeKind

/**
 * The prompts a tuning session asks for. The order of the takes and the
 * measuring are the engine's (ari-voice `tuning`) and are tested there; which
 * sentence each decoy is stays the app's.
 */
class SensitivityTunerTest {

    @Test
    fun `the prompts follow the engine's order and never repeat a decoy`() {
        val kinds = List(12) { if (it % 2 == 0) FfiTakeKind.PHRASE else FfiTakeKind.DECOY }
        val takes = SensitivityTuner.takeList(kinds)

        assertEquals(kinds, takes.map { it.kind })
        val decoys = takes.filter { it.kind == FfiTakeKind.DECOY }.map { it.promptRes }
        assertEquals("a repeated decoy measures one word twice", decoys.size, decoys.distinct().size)
    }
}
