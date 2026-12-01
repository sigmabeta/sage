package net.sigmabeta.sage.testing.uitest

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import java.io.File
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertEquals

/** The PNG is written without a platform encoder, so it is read back with one. */
class ScreenshotPixelsTest {
    @Test
    fun theScreenshotShowsWhatWasOnScreen() {
        val run = Run()
        run.failing(AssertionError("wrong"), content = {
            with(LocalDensity.current) {
                Box(Modifier.fillMaxSize().background(Color(0xFF102030))) {
                    Box(
                        Modifier.offset(x = BLOCK_X.toDp(), y = BLOCK_Y.toDp())
                            .size(BLOCK_SIZE.toDp())
                            .background(Color(0xFFE08040)),
                    )
                }
            }
        })

        val image = ImageIO.read(File(run.artifacts, "ScreenshotPixelsTest.theScreenshotShowsWhatWasOnScreen.png"))
        assertEquals(1024 to 768, image.width to image.height)
        assertEquals(0xFF102030.toInt(), image.getRGB(0, 0))
        assertEquals(0xFFE08040.toInt(), image.getRGB(BLOCK_X, BLOCK_Y))
        assertEquals(0xFFE08040.toInt(), image.getRGB(BLOCK_X + BLOCK_SIZE - 1, BLOCK_Y + BLOCK_SIZE - 1))
        assertEquals(0xFF102030.toInt(), image.getRGB(BLOCK_X + BLOCK_SIZE, BLOCK_Y + BLOCK_SIZE))
        assertEquals(0xFF102030.toInt(), image.getRGB(image.width - 1, image.height - 1))
    }

    private companion object {
        const val BLOCK_X = 100
        const val BLOCK_Y = 40
        const val BLOCK_SIZE = 20
    }
}
