package dev.heyari.ari.ui.bugreport

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class BugReportUiStateTest {

    @Test
    fun `an ordinary report publishes what was typed`() {
        assertEquals("It froze", BugReportUiState(description = " It froze\n").publicDescription)
    }

    @Test
    fun `a skill's report names the skill after what was typed`() {
        val state = BugReportUiState(description = "Wrong town", skill = "Weather (dev.heyari.weather)")
        assertEquals("Wrong town\n\nSkill: Weather (dev.heyari.weather)", state.publicDescription)
    }

    @Test
    fun `a skill alone is not enough to send`() {
        assertFalse(BugReportUiState(skill = "Weather (dev.heyari.weather)").canSend)
    }
}
