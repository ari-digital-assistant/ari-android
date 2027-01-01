package dev.heyari.ari.bugreport

import javax.inject.Inject
import javax.inject.Singleton

/**
 * Carries the three things a bug report needs that it cannot fetch for itself.
 *
 * A screenshot has to be taken *before* navigating, because by the time the
 * report screen exists the screen worth capturing is gone. A crash trace comes
 * off disk on the next launch, and consuming it is a one-shot: an offer that
 * reappears every launch is nagging. The skill is the one whose page the report
 * was started from.
 *
 * None survives a process death, and none needs to — the screenshot is
 * of a screen that is no longer showing, and the crash file is still on disk
 * until it is consumed.
 */
@Singleton
class BugReportHandoff @Inject constructor() {

    private var screenshot: ByteArray? = null
    private var crashTrace: String? = null
    private var skill: String? = null

    fun offer(screenshot: ByteArray? = null, crashTrace: String? = null, skill: String? = null) {
        this.screenshot = screenshot
        this.crashTrace = crashTrace
        this.skill = skill
    }

    /** Reads and clears, so a second report does not inherit the first's screen. */
    fun take(): Handoff {
        val taken = Handoff(screenshot, crashTrace, skill)
        screenshot = null
        crashTrace = null
        skill = null
        return taken
    }

    data class Handoff(val screenshot: ByteArray?, val crashTrace: String?, val skill: String?)
}
