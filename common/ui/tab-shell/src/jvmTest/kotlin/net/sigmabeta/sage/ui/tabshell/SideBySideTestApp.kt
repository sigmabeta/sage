package net.sigmabeta.sage.ui.tabshell

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import cafe.adriel.voyager.core.screen.Screen
import cafe.adriel.voyager.navigator.LocalNavigator
import net.sigmabeta.sage.list.WidthClass
import net.sigmabeta.sage.ui.navscaffold.ShellNavItem
import net.sigmabeta.sage.webshell.BrowserHistoryBridge
import net.sigmabeta.sage.webshell.BrowserNavigation

/** A list with its chosen item beside it in a wide window. */
internal object SideList : Screen {
    override val key: String = "side-list"

    @Composable
    override fun Content() {
        val app = LocalSideApp.current
        val visit = LocalSideVisit.current
        SideLayoutEffect(this)
        val own = app.filter?.let(::SideFilteredList) ?: this
        ReportShellRoute(app.chosen?.takeIf { app.isWide || app.opensChosen(visit) } ?: own)
        Text("List chosen=${app.chosen?.id}" + app.filter?.let { " filter=$it" }.orEmpty())
    }
}

/** What [SideList] reports while it is filtered, and what its address opens. */
internal data class SideFilteredList(val filter: String) : Screen {
    override val key: String get() = "side-list/$filter"

    @Composable
    override fun Content() = Text("Linked list filter=$filter")
}

/** An item of [SideList]: beside it in a wide window. */
internal data class SideItem(val id: String) : ShellItemScreen {
    override val key: String get() = "side-item/$id"
    override val listScreen: Screen? = null

    @Composable
    override fun Content() {
        SideLayoutEffect(this)
        Text("Item $id")
    }
}

/** An item beside [SideItem], which is beside its own list. */
internal data class SideSubItem(
    val id: String,
    override val listScreen: Screen? = SideItem("a"),
) : ShellItemScreen {
    override val key: String get() = "side-sub/$id"

    @Composable
    override fun Content() = Text("Sub $id")
}

/** A part of an item, which is a page of its own at every width. */
internal data class SidePart(val item: String, val id: String) : ShellItemScreen {
    override val key: String get() = "side-part/$item/$id"
    override val listScreen: Screen get() = SideItem(item)
    override val isPageWhenWide: Boolean = true

    @Composable
    override fun Content() {
        SideLayoutEffect(this)
        Text("Part $id of $item")
    }
}

/** A page that is no item. One whose name starts with [HIDDEN] has no address. */
internal data class SidePage(val name: String) : Screen {
    override val key: String get() = "side-page/$name"

    /** What the app knows about the page and its address doesn't say. */
    var title: String? = null

    @Composable
    override fun Content() {
        val app = LocalSideApp.current
        val navigator = LocalShellNavigator.current
        SideEffect { app.navigators[key] = navigator }
        Text("Page $name" + title?.let { " title=$it" }.orEmpty())
    }
}

/** A page with an option that its address has and its key doesn't. */
internal data class SideSheet(val name: String, val size: String? = null) : Screen {
    override val key: String get() = "side-sheet/$name"

    @Composable
    override fun Content() = Text("Sheet $name size=$size")
}

/** One stay on the list's tab. */
internal class SideVisit

private val LocalSideVisit = staticCompositionLocalOf { SideVisit() }

internal val LocalSideApp = staticCompositionLocalOf<SideBySideTestApp> { error("No app") }

/** The layout rule of an app, run by the top screen: it owns the choice, and the shell the rest. */
@Composable
private fun SideLayoutEffect(screen: Screen) {
    val app = LocalSideApp.current
    val navigator = LocalShellNavigator.current
    val visit = LocalSideVisit.current
    val isTop = LocalNavigator.current?.lastItem?.key == screen.key
    val isWide = app.isWide
    SideEffect { app.navigators[screen.key] = navigator }
    LaunchedEffect(navigator, screen, isTop, isWide, navigator.address) {
        if (isTop && app.hasRule) app.layOut(screen, navigator, visit)
    }
}

private class SideTab(key: String, root: Screen) :
    ShellTab(
        navItem = ShellNavItem(key = key, label = "Tab $key", icon = { Box(Modifier.size(24.dp)) }),
        root = root,
    ) {
    @Composable
    override fun Content() {
        CompositionLocalProvider(LocalSideVisit provides remember { SideVisit() }) { super.Content() }
    }
}

private val sideTabs = listOf(
    SideTab("list", SideList),
    SideTab("other", SidePage("other-root")),
    SideTab("third", SidePage("third-root")),
)

internal const val HIDDEN = "hidden"

private fun encodeSide(target: ShellTarget): String? = when (val screen = target.screen) {
    null -> "/${target.tabKey}"
    is SideFilteredList -> "/${target.tabKey}?x=${screen.filter}"
    is SideItem -> "/${target.tabKey}/item/${screen.id}"
    is SideSubItem -> "/${target.tabKey}/sub/${screen.id}"
    is SidePart -> "/${target.tabKey}/part/${screen.item}/${screen.id}"
    is SideSheet -> "/${target.tabKey}/sheet/${screen.name}" + screen.size?.let { "?x=$it" }.orEmpty()
    is SidePage -> if (screen.name.startsWith(HIDDEN)) null else "/${target.tabKey}/page/${screen.name}"
    else -> null
}

private fun decodeSide(address: String): ShellTarget? {
    val parts = address.substringBefore('?').split('/').filter { it.isNotEmpty() }
    val filter = address.substringAfter("?x=", "").ifEmpty { null }
    val tabKey = parts.firstOrNull() ?: return null
    return when (parts.getOrNull(1)) {
        null -> ShellTarget(tabKey, filter?.let(::SideFilteredList))
        "sub" -> ShellTarget(tabKey, SideSubItem(parts[2]))
        "item" -> ShellTarget(tabKey, SideItem(parts[2]))
        "part" -> ShellTarget(tabKey, SidePart(parts[2], parts[3]), backStack = listOf(SideItem(parts[2])))
        "page" -> ShellTarget(tabKey, SidePage(parts[2]))
        "sheet" -> ShellTarget(tabKey, SideSheet(parts[2], filter))
        else -> null
    }
}

internal fun sideBridge(history: FakeBrowserHistory): BrowserNavigation<ShellTarget> = BrowserHistoryBridge(
    history = history,
    stateTag = "test-app",
    encode = ::encodeSide,
    decode = ::decodeSide,
    fallback = ShellTarget("list"),
)

/** An app with a list, its items and their parts, side by side in a wide window, over [history]. */
internal class SideBySideTestApp(
    val history: FakeBrowserHistory,
    private val bridge: BrowserNavigation<ShellTarget>? = sideBridge(history),
) {
    var widthClass: WidthClass by mutableStateOf(WidthClass.COMPACT)
    val isWide: Boolean get() = widthClass == WidthClass.EXPANDED
    var chosen: SideItem? by mutableStateOf(null)
    var filter: String? by mutableStateOf(null)
    var hasRule = true
    var isShown by mutableStateOf(true)
    private var wasWide by mutableStateOf(false)
    private var visit: SideVisit? by mutableStateOf(null)

    /** The shell's navigator, as the top bar gets it, and each screen's own. */
    lateinit var shell: ShellNavigator
    val navigators = mutableMapOf<String, ShellNavigator>()

    /** Every address that was followed. */
    val followed = mutableListOf<ShellAddress>()

    val urls: List<String> get() = history.entries.map { it.url.removePrefix("/") }

    fun opensChosen(visit: SideVisit): Boolean = wasWide || visit !== this.visit

    fun layOut(screen: Screen, navigator: ShellNavigator, visit: SideVisit) {
        val address = navigator.address?.takeIf { it.target.tabKey == "list" && it.take() }
        address?.let(followed::add)
        val named = address?.target?.screen as? SideItem
        when (screen) {
            is SidePart -> {
                chosen = SideItem(screen.item)
                navigator.rearrange(if (isWide) listOf(screen) else listOf(SideItem(screen.item), screen))
            }

            is SideItem -> {
                chosen = screen
                if (isWide) navigator.rearrange(emptyList(), open = screen) else navigator.rearrange(listOf(screen))
            }

            else -> {
                // Going back to a narrow list leaves nothing chosen.
                if (address != null || (!isWide && !opensChosen(visit))) chosen = named
                val open = chosen
                if (!isWide && open != null) navigator.rearrange(listOf(open))
            }
        }
        wasWide = isWide
        this.visit = visit
    }

    /** Chooses [id] in the list, as a person would. */
    fun choose(id: String) {
        if (isWide) chosen = SideItem(id) else shell.push(SideItem(id))
    }

    @Composable
    fun Content() {
        if (!isShown) return
        MaterialTheme {
            CompositionLocalProvider(LocalShellBrowserNavigation provides bridge, LocalSideApp provides this) {
                SageTabShell(
                    tabs = sideTabs,
                    widthClass = widthClass,
                    topBar = remember {
                        ShellTopBarOptions(
                            menuDescription = "Menu",
                            backDescription = "Back",
                            onMenu = null,
                            actions = {
                                val navigator = LocalShellNavigator.current
                                SideEffect { shell = navigator }
                            },
                        )
                    },
                )
            }
        }
    }
}
