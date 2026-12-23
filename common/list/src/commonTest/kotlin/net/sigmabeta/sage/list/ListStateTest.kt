package net.sigmabeta.sage.list

import net.sigmabeta.sage.components.ListModel
import net.sigmabeta.sage.components.TitleBarModel
import net.sigmabeta.sage.testing.FakeStringProvider
import net.sigmabeta.sage.ui.StringProvider
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ListStateTest {
    private open class BaseState : ListState() {
        override fun title(stringProvider: StringProvider) = TitleBarModel()

        override fun toListItems(stringProvider: StringProvider): List<ListModel> = emptyList()
    }

    private class DefaultState : BaseState()

    private class BottomState : BaseState() {
        override val staysAtBottom = true
    }

    @Test
    fun `toActual carries staysAtBottom`() {
        val actual = BottomState().toActual(FakeStringProvider.ids())

        assertTrue(actual.staysAtBottom)
    }

    @Test
    fun `staysAtBottom defaults to false`() {
        val actual = DefaultState().toActual(FakeStringProvider.ids())

        assertFalse(actual.staysAtBottom)
    }

    @Test
    fun `ListStateActual staysAtBottom defaults to false`() {
        assertFalse(ListStateActual().staysAtBottom)
    }
}
