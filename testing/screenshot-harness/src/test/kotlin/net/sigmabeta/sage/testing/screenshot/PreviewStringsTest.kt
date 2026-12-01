package net.sigmabeta.sage.testing.screenshot

import androidx.compose.runtime.AbstractApplier
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Composition
import androidx.compose.runtime.Recomposer
import net.sigmabeta.sage.ui.SageStringId
import net.sigmabeta.sage.ui.StringProvider
import org.jetbrains.compose.resources.ExperimentalResourceApi
import org.jetbrains.compose.resources.LocalResourceReader
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame

@OptIn(ExperimentalResourceApi::class)
class PreviewStringsTest {
    private enum class Id : SageStringId { TITLE, SUBTITLE }

    private val reachable = "probe/ten-bytes.bin"

    /** Composes [content] once, with no UI, and returns what it produced. */
    private fun <T> compose(content: @Composable () -> T): T {
        val recomposer = Recomposer(EmptyCoroutineContext)
        val composition = Composition(NoopApplier, recomposer)
        var result: T? = null
        composition.setContent { result = content() }
        composition.dispose()
        recomposer.cancel()
        @Suppress("UNCHECKED_CAST")
        return result as T
    }

    private object NoopApplier : AbstractApplier<Unit>(Unit) {
        override fun insertTopDown(index: Int, instance: Unit) = Unit
        override fun insertBottomUp(index: Int, instance: Unit) = Unit
        override fun remove(index: Int, count: Int) = Unit
        override fun move(from: Int, to: Int, count: Int) = Unit
        override fun onClear() = Unit
    }

    @Test
    fun readsEachIdThroughTheLookupWithTheClasspathReaderInPlaceWhenTheProbeIsReachable() {
        val readers = mutableListOf<Any?>()

        val provider: StringProvider = compose {
            rememberPreviewStringProvider(reachable, Id.entries) { id ->
                readers += LocalResourceReader.current
                "text of $id"
            }
        }

        assertEquals("text of TITLE", provider.getString(Id.TITLE))
        assertEquals("text of SUBTITLE", provider.getString(Id.SUBTITLE))
        readers.forEach { assertSame(ClasspathResourceReader, it) }
        assertEquals(Id.entries.size, readers.size)
    }

    @Test
    fun showsTheIdNamesAndNeverCallsTheLookupWhenTheProbeIsNotReachable() {
        var lookups = 0

        val provider: StringProvider = compose {
            rememberPreviewStringProvider("probe/none.bin", Id.entries) {
                lookups++
                "unused"
            }
        }

        assertEquals("TITLE", provider.getString(Id.TITLE))
        assertEquals("SUBTITLE", provider.getString(Id.SUBTITLE))
        assertEquals(0, lookups)
    }
}
