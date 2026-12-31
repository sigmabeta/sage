package net.sigmabeta.sage.ui.library.preview

import net.sigmabeta.sage.testing.screenshot.ScreenshotTest
import org.junit.Test

class ScanScreenshots : ScreenshotTest() {
    @Test
    fun scanStatus() = snapshot { ScanStatus(widthClass = widthClass) }

    @Test
    fun scanStatusIdle() = snapshot { ScanStatusIdle(widthClass = widthClass) }

    @Test
    fun scanStatusFailed() = snapshot { ScanStatusFailed(widthClass = widthClass) }

    @Test
    fun scanCardScanning() = snapshot { ScanCardScanning() }

    @Test
    fun scanStatusPages() = snapshot { ScanStatusPages(widthClass = widthClass) }

    @Test
    fun scanCardLongNames() = snapshot { ScanCardLongNames() }

    @Test
    fun scanCardPages() = snapshot { ScanCardPages() }

    @Test
    fun scanCardComplete() = snapshot { ScanCardComplete() }

    @Test
    fun scanCardFailed() = snapshot { ScanCardFailed() }
}
