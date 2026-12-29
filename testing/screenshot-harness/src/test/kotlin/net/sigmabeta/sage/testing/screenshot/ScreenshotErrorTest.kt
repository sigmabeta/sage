package net.sigmabeta.sage.testing.screenshot

import kotlin.test.Test
import kotlin.test.assertEquals

class ScreenshotErrorTest {
    private val fixedFrame = StackTraceElement("ScreenshotFixture", "error", "Fixture.kt", 1)

    @Test
    fun theErrorHasTheSharedMessageAndOneFixedStackFrame() {
        val error = screenshotError()

        assertEquals("Screenshot fixture", error.message)
        assertEquals(listOf(fixedFrame), error.stackTrace.toList())
    }

    @Test
    fun aMessageChangesOnlyTheMessageNotTheStackFrame() {
        val error = screenshotError("Could not load songs")

        assertEquals("Could not load songs", error.message)
        assertEquals(listOf(fixedFrame), error.stackTrace.toList())
    }
}
