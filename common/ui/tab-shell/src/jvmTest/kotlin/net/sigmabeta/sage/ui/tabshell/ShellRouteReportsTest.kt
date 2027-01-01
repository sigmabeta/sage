package net.sigmabeta.sage.ui.tabshell

import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.SaverScope
import cafe.adriel.voyager.core.screen.Screen
import net.sigmabeta.sage.ui.navscaffold.ShellNavItem
import kotlin.test.Test
import kotlin.test.assertEquals

/** What a list shows once the item that was beside it is gone. */
class ShellRouteReportsTest {
    private val root = SidePage("root")
    private val tab = object : ShellTab(ShellNavItem(key = "list", label = "List", icon = {}), root) {}
    private val filtered = SideFilteredList("1")
    private val reports = ShellRouteReports()

    private fun ShellRouteReports.select(id: String) = record(tab, root.key, SideItem(id))

    private fun ShellRouteReports.afterSelection(): Screen? {
        dropSelection(tab.key, root)
        return routeFor(tab, root).screen
    }

    @Test
    fun `a list shows its last own report again, or itself`() {
        reports.select("a")
        assertEquals(null, reports.afterSelection())

        reports.record(tab, root.key, filtered)
        reports.select("a")
        reports.select("b")
        assertEquals(SideItem("b"), reports.routeFor(tab, root).screen)
        assertEquals(filtered, reports.afterSelection())
    }

    @Test
    fun `an item that reports another item keeps it`() {
        val item = SideItem("a")
        reports.record(tab, item.key, SideItem("b"))
        reports.dropSelection(tab.key, item)
        assertEquals(SideItem("b"), reports.routeFor(tab, item).screen)
    }

    @Test
    fun `a list's own report is saved with the item beside it`() {
        reports.record(tab, root.key, filtered)
        reports.select("a")

        @Suppress("UNCHECKED_CAST")
        val saver = ShellRouteReports.Saver as Saver<ShellRouteReports, Any>
        val saved = with(saver) { SaverScope { true }.save(reports) }
        val restored = checkNotNull(saver.restore(checkNotNull(saved)))

        assertEquals(SideItem("a"), restored.routeFor(tab, root).screen)
        assertEquals(filtered, restored.afterSelection())
    }
}
