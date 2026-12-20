package net.sigmabeta.sage.ui.componentlibrary

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.v2.runComposeUiTest
import net.sigmabeta.sage.ui.composables.LocalSageRenderers
import net.sigmabeta.sage.ui.composables.SageRenderers
import kotlin.test.Test
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class ComponentLibraryHostTest {
    @Test
    fun `host copies the list-item debug overlay flag from the app renderers`() = runComposeUiTest {
        var observed: Boolean? = null
        val appRenderers = SageRenderers(showListItemDebugOverlay = true)
        setContent {
            CompositionLocalProvider(LocalSageRenderers provides appRenderers) {
                ComponentLibraryHost(style = ComponentLibraryStyle()) {
                    observed = LocalSageRenderers.current.showListItemDebugOverlay
                }
            }
        }
        waitForIdle()
        assertTrue(observed == true, "ComponentLibraryHost dropped showListItemDebugOverlay")
    }
}
