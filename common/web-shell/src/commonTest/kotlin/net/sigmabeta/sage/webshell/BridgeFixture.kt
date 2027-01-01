package net.sigmabeta.sage.webshell

/** Routes are plain strings: "home" is "/", anything else is "/<name>"; only a few names are known. */
object TestCodec {
    val known = setOf("home", "a", "b", "c")

    fun encode(route: String): String? = when (route) {
        "home" -> "/"
        "hidden" -> null
        else -> "/$route"
    }

    fun decode(location: String): String? {
        val path = location.substringBefore('?')
        if (path == "/" || path.isEmpty()) return "home"
        val name = path.removePrefix("/")
        return name.takeIf { it in known }
    }
}

class RecordingShell(var pending: Boolean = false) : ShellNavigation<String> {
    val visited = mutableListOf<String>()
    var failOnce = false

    /** Reports back into the bridge from inside navigateTo, the way a real shell does. */
    var echoInto: BrowserNavigation<String>? = null
    override val isExternalNavigationPending: Boolean get() = pending

    override fun navigateTo(route: String) {
        visited += route
        echoInto?.onRouteChanged(route, push = true)
        if (failOnce) {
            failOnce = false
            error("navigation failed")
        }
    }
}

fun bridge(
    history: FakeBrowserHistory,
    decode: (String) -> String? = TestCodec::decode,
    encode: (String) -> String? = TestCodec::encode,
    decorate: (String) -> String = { it },
) = BrowserHistoryBridge(history, "app", encode, decode, "home", decorate)

/** The state the bridge writes at [depth], with the address of the entry [behind] when that is known. */
fun taggedState(depth: Int, behind: String? = null): Map<String, Any?> =
    mapOf("app" to true, "depth" to depth) + listOfNotNull(behind?.let { "behind" to it })
