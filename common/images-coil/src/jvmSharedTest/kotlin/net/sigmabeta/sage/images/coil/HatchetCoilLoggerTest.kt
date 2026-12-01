package net.sigmabeta.sage.images.coil

import coil3.util.Logger
import net.sigmabeta.sage.analytics.Analytics
import net.sigmabeta.sage.analytics.AnalyticsScreenId
import net.sigmabeta.sage.appcomm.SageAction
import net.sigmabeta.sage.appcomm.SageEvent
import net.sigmabeta.sage.logging.Hatchet
import net.sigmabeta.sage.logging.Severity
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertSame
import kotlin.test.assertTrue

class HatchetCoilLoggerTest {
    private val hatchet = RecordingHatchet()
    private val analytics = RecordingAnalytics()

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
            hatchet.messages.clear()
            logger().log("tag", level, "plain message", null)
            assertEquals(listOf(severity to "plain message"), hatchet.messages, level.name)
        }
        assertTrue(analytics.errors.isEmpty())
    }

    @Test
    fun aBlankMessageIsStillLogged() {
        logger().log("tag", Logger.Level.Info, null, null)
        assertEquals(listOf(Severity.INFO to "Somehow a blank message"), hatchet.messages)
    }

    @Test
    fun aThrowableIsLoggedAsAnErrorAndReportedToAnalyticsWhatEverTheLevel() {
        val failure = IllegalStateException("decode failed")
        logger().log("tag", Logger.Level.Debug, "Request failed", failure)

        assertEquals(listOf(Severity.ERROR to "Request failed"), hatchet.messages)
        val error = analytics.errors.single()
        assertEquals("ImageLoading", error.operation)
        assertEquals("Request failed", error.description)
        assertSame(failure, error.cause)
    }

    @Test
    fun aThrowableWithoutAMessageFallsBackToItsOwnMessage() {
        logger().log("tag", Logger.Level.Error, null, IllegalStateException("boom"))
        assertEquals(listOf(Severity.ERROR to "boom"), hatchet.messages)
        assertEquals("boom", analytics.errors.single().description)
    }

    @Test
    fun aThrowableWithNoMessageAtAllIsReportedAsUnknown() {
        val failure = RuntimeException()
        logger().log("tag", Logger.Level.Error, null, failure)
        assertEquals(listOf(Severity.ERROR to "Unknown error."), hatchet.messages)
        assertSame(failure, analytics.errors.single().cause)
    }

    @Test
    fun aMessageNamingAnExceptionIsAnErrorEvenWithoutAThrowable() {
        logger().log("tag", Logger.Level.Warn, "java.io.IOException: closed", null)

        assertEquals(listOf(Severity.ERROR to "java.io.IOException: closed"), hatchet.messages)
        val error = analytics.errors.single()
        assertIs<RuntimeException>(error.cause)
        assertEquals("io.IOException: closed", error.cause.message)
    }

    private class RecordingHatchet : Hatchet {
        val messages = mutableListOf<Pair<Int, String>>()

        override fun v(message: String) = log(Severity.VERBOSE, message)
        override fun d(message: String) = log(Severity.DEBUG, message)
        override fun i(message: String) = log(Severity.INFO, message)
        override fun w(message: String) = log(Severity.WARN, message)
        override fun e(message: String) = log(Severity.ERROR, message)
        override fun log(severity: Int, message: String) {
            messages += severity to message
        }
    }

    private class RecordingAnalytics : Analytics {
        data class Reported(val operation: String, val description: String, val cause: Throwable)

        val errors = mutableListOf<Reported>()

        override fun logError(failedOperationName: String, errorString: String, error: Throwable) {
            errors += Reported(failedOperationName, errorString, error)
        }

        override fun logScreenView(action: SageAction, screen: AnalyticsScreenId) = Unit
        override fun logAction(action: SageAction, fromScreen: AnalyticsScreenId) = Unit
        override fun logEvent(event: SageEvent) = Unit
        override fun logAutoRefresh() = Unit
    }
}
