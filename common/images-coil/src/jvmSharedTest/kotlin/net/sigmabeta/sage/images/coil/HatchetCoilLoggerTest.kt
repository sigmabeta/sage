package net.sigmabeta.sage.images.coil

import coil3.util.Logger
import net.sigmabeta.sage.logging.Severity
import net.sigmabeta.sage.testing.FakeAnalytics
import net.sigmabeta.sage.testing.LogEntry
import net.sigmabeta.sage.testing.RecordingHatchet
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertSame
import kotlin.test.assertTrue

class HatchetCoilLoggerTest {
    private val hatchet = RecordingHatchet()
    private val analytics = FakeAnalytics()

    private fun logger(level: Logger.Level = Logger.Level.Verbose) =
        HatchetCoilLogger(hatchet, analytics, level)

    @Test
    fun theMinimumLevelIsTheOneTheCallerChose() {
        assertEquals(Logger.Level.Warn, logger(Logger.Level.Warn).minLevel)
        assertEquals(Logger.Level.Verbose, logger(Logger.Level.Verbose).minLevel)
    }

    @Test
    fun eachCoilLevelMapsToTheMatchingHatchetSeverity() {
        val expected = mapOf(
            Logger.Level.Verbose to Severity.VERBOSE,
            Logger.Level.Debug to Severity.DEBUG,
            Logger.Level.Info to Severity.INFO,
            Logger.Level.Warn to Severity.WARN,
            Logger.Level.Error to Severity.ERROR,
        )
        expected.forEach { (level, severity) ->
            logger().log("tag", level, "plain message", null)
            assertEquals(LogEntry(severity, "plain message"), hatchet.entries.last(), level.name)
        }
        assertEquals(expected.size, hatchet.entries.size)
        assertTrue(analytics.errors.isEmpty())
    }

    @Test
    fun aBlankMessageIsStillLogged() {
        logger().log("tag", Logger.Level.Info, null, null)
        assertEquals(listOf(LogEntry(Severity.INFO, "Somehow a blank message")), hatchet.entries)
    }

    @Test
    fun aThrowableIsLoggedAsAnErrorAndReportedToAnalyticsWhatEverTheLevel() {
        val failure = IllegalStateException("decode failed")
        logger().log("tag", Logger.Level.Debug, "Request failed", failure)

        assertEquals(listOf(LogEntry(Severity.ERROR, "Request failed")), hatchet.entries)
        val error = analytics.errors.single()
        assertEquals("ImageLoading", error.operationName)
        assertEquals("Request failed", error.message)
        assertSame(failure, error.error)
    }

    @Test
    fun aThrowableWithoutAMessageFallsBackToItsOwnMessage() {
        logger().log("tag", Logger.Level.Error, null, IllegalStateException("boom"))
        assertEquals(listOf(LogEntry(Severity.ERROR, "boom")), hatchet.entries)
        assertEquals("boom", analytics.errors.single().message)
    }

    @Test
    fun aThrowableWithNoMessageAtAllIsReportedAsUnknown() {
        val failure = RuntimeException()
        logger().log("tag", Logger.Level.Error, null, failure)
        assertEquals(listOf(LogEntry(Severity.ERROR, "Unknown error.")), hatchet.entries)
        assertSame(failure, analytics.errors.single().error)
    }

    @Test
    fun aMessageNamingAnExceptionIsAnErrorEvenWithoutAThrowable() {
        logger().log("tag", Logger.Level.Warn, "java.io.IOException: closed", null)

        assertEquals(listOf(LogEntry(Severity.ERROR, "java.io.IOException: closed")), hatchet.entries)
        val error = analytics.errors.single()
        assertIs<RuntimeException>(error.error)
        assertEquals("io.IOException: closed", error.error.message)
    }
}
