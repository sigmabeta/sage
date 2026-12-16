package net.sigmabeta.sage.ui.strings

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.v2.runComposeUiTest
import kotlinx.coroutines.test.runTest
import net.sigmabeta.sage.ui.SageStringId
import net.sigmabeta.sage.ui.StringProvider
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class StringResourcesTest {
    private enum class Id : SageStringId { TITLE, GREETING }

    @Test
    fun `a missing resource fails naming the id and looked up key`() = runTest {
        val failure = assertFailsWith<IllegalStateException> {
            loadStringTable(listOf(Id.GREETING), emptyMap())
        }

        val message = failure.message.orEmpty()
        assertTrue("GREETING" in message, message)
        assertTrue("\"greeting\"" in message, message)
    }

    @Test
    fun `rememberStringProvider maps every id through its lookup`() = runComposeUiTest {
        var provider: StringProvider? = null
        setContent {
            provider = rememberStringProvider(Id.entries) { id ->
                if (id == Id.TITLE) "Title" else "Hello"
            }
        }
        waitForIdle()

        assertEquals("Title", provider?.getString(Id.TITLE))
        assertEquals("Hello", provider?.getString(Id.GREETING))
    }

    @Test
    fun `an id outside the table goes to onMissing`() = runComposeUiTest {
        var provider: StringProvider? = null
        setContent {
            provider = rememberStringProvider(listOf(Id.TITLE), onMissing = { id -> "<$id>" }) {
                "Title"
            }
        }
        waitForIdle()

        assertEquals("Title", provider?.getString(Id.TITLE))
        assertEquals("<GREETING>", provider?.getString(Id.GREETING))
    }

    @Test
    fun `an id outside the table fails naming it by default`() = runComposeUiTest {
        var provider: StringProvider? = null
        setContent {
            provider = rememberStringProvider(listOf(Id.TITLE)) { "Title" }
        }
        waitForIdle()

        val failure = assertFailsWith<IllegalStateException> { provider?.getString(Id.GREETING) }
        assertTrue("GREETING" in failure.message.orEmpty(), failure.message)
    }
}
