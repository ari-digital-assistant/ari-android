package dev.heyari.ari.bugreport

import uniffi.ari_ffi.FfiAttachment
import uniffi.ari_ffi.FfiFiledReport
import uniffi.ari_ffi.filedReportExpiresAtMs
import uniffi.ari_ffi.filedReportIsExpired
import java.io.File

/*
 * A bug report, its attachments and the reports this phone has filed are the
 * engine's (ari-voice `bug_report`): the wire format, the scrubber, staging,
 * sending and the filed list all live there. These are the few conveniences
 * the screens want on top.
 */

/** The staged file's size on disk. */
val FfiAttachment.bytes: Long get() = File(path).length()

/** When the stored files go, whether or not anybody asks. */
val FfiFiledReport.expiresAtMillis: Long get() = filedReportExpiresAtMs(this)

fun FfiFiledReport.isExpired(nowMillis: Long): Boolean = filedReportIsExpired(this, nowMillis)
