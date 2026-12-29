package net.sigmabeta.sage.testing.screenshot

/**
 * The throwable for an `LCE.Error` fixture in a preview or screenshot test.
 *
 * Error rows render the exception's first stack frame, which would otherwise name the fixture file
 * and line, so adding a line above a fixture would change its golden. Give the exception one fixed
 * [StackTraceElement] instead. [message] is the exception's message; the default keeps existing
 * goldens unchanged.
 */
fun screenshotError(message: String = "Screenshot fixture"): Throwable =
    IllegalStateException(message).apply {
        stackTrace = arrayOf(
            StackTraceElement("ScreenshotFixture", "error", "Fixture.kt", 1),
        )
    }
