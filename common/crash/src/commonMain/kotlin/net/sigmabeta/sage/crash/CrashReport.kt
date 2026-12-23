package net.sigmabeta.sage.crash

import kotlinx.serialization.Serializable

/**
 * An uncaught exception as kept on the device, for a crash-log screen to show in full: what was thrown and
 * where, the build it happened in, and the errors logged before it ([recentErrors], from
 * `Hatchet.recentErrors`). It holds messages, so it never leaves the device as it is: [StoredCrashes]
 * reduces it to what a `crash` Event may carry.
 *
 * Stored as JSON. Installed apps have such files, so a field's name and type must not change, and a new
 * field needs a default.
 */
@Serializable
data class CrashReport(
    val timestampMs: Long,
    val threadName: String,
    val exceptionClass: String,
    val message: String?,
    val stackTrace: String,
    val appVersionName: String,
    val appVersionCode: Int,
    val appBuildBranch: String,
    val isDebugBuild: Boolean,
    /** The errors logged before the crash, oldest first. */
    val recentErrors: List<RecentError>,
    /**
     * The stack as types and frames only, taken from the exception itself, so no message can be in it. Null
     * in a file from before this field; [stackTrace] is then all there is. Empty if it could not be built.
     */
    val structuralStack: String? = null,
) {
    /** The serializable form of a `HatchetError`. */
    @Serializable
    data class RecentError(
        val timestampMs: Long,
        val tag: String,
        val thread: String,
        val message: String,
    )
}
