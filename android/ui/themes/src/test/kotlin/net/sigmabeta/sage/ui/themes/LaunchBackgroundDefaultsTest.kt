package net.sigmabeta.sage.ui.themes

import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.toArgb
import net.sigmabeta.sage.testing.assertLaunchBackgroundMatches
import org.junit.Test
import java.io.File

class LaunchBackgroundDefaultsTest {
    @Test
    fun `the default launch background is Material 3's baseline`() {
        assertLaunchBackgroundMatches(
            resourceDirectory = File("src/main/res"),
            lightBackground = lightColorScheme().background.toArgb(),
            darkBackground = darkColorScheme().background.toArgb(),
        )
    }
}
