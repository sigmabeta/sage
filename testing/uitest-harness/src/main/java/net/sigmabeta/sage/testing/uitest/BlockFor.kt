package net.sigmabeta.sage.testing.uitest

import kotlin.time.Duration

internal actual fun blockFor(duration: Duration) = Thread.sleep(duration.inWholeMilliseconds)
