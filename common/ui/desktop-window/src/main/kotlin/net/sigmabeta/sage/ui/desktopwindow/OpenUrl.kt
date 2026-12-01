package net.sigmabeta.sage.ui.desktopwindow

import java.awt.Desktop
import java.io.IOException
import java.net.URI

/** What [openUrl] did with a link. */
sealed interface OpenUrlResult {
    /** The platform was asked to open it. */
    data object Opened : OpenUrlResult

    /** The link was not opened because it is not an allowed web link; [reason] says why. */
    data class Rejected(val reason: String) : OpenUrlResult

    /** This machine cannot open links: no desktop, or a headless one. */
    data object Unsupported : OpenUrlResult

    /** The platform tried and failed. */
    data class Failed(val cause: Exception) : OpenUrlResult
}

/** The platform's way of opening a link, split out so the policy around it needs no desktop. */
interface UrlBrowser {
    /** Whether [browse] can work at all on this machine. */
    fun canBrowse(): Boolean

    fun browse(uri: URI)
}

/** The AWT browser: `xdg-open` on Linux, `open` on macOS, `cmd /c start` on Windows. */
object AwtBrowser : UrlBrowser {
    override fun canBrowse(): Boolean = Desktop.isDesktopSupported() &&
        Desktop.getDesktop().isSupported(Desktop.Action.BROWSE)

    override fun browse(uri: URI) = Desktop.getDesktop().browse(uri)
}

/** The schemes a link may have by default: web links only. */
val WebSchemes: Set<String> = setOf("http", "https")

/**
 * Opens [url] in the platform browser, if its scheme (compared without regard to case) is in
 * [allowedSchemes].
 *
 * Never throws for a bad link or a platform that cannot or will not open it: the outcome comes back
 * as an [OpenUrlResult] so the caller can log it or tell the user. A link that is not text a browser
 * could take, such as a relative path, has no scheme and is rejected.
 */
fun openUrl(
    url: String,
    allowedSchemes: Set<String> = WebSchemes,
    browser: UrlBrowser = AwtBrowser,
): OpenUrlResult {
    val uri = runCatching { URI(url) }.getOrNull()
    val rejection = rejectionOf(uri, allowedSchemes)

    return when {
        rejection != null -> OpenUrlResult.Rejected(rejection)
        !browser.canBrowse() -> OpenUrlResult.Unsupported
        else -> browseSafely(browser, checkNotNull(uri))
    }
}

/** Why [uri] may not be opened, or `null` when it may. */
private fun rejectionOf(uri: URI?, allowedSchemes: Set<String>): String? {
    val scheme = uri?.scheme?.lowercase()
    return when {
        uri == null -> "not a valid link"
        scheme == null -> "the link has no scheme"
        scheme !in allowedSchemes.map { it.lowercase() } -> "scheme $scheme is not allowed"
        else -> null
    }
}

private fun browseSafely(browser: UrlBrowser, uri: URI): OpenUrlResult = try {
    browser.browse(uri)
    OpenUrlResult.Opened
} catch (e: IOException) {
    OpenUrlResult.Failed(e)
} catch (e: SecurityException) {
    OpenUrlResult.Failed(e)
} catch (e: UnsupportedOperationException) {
    OpenUrlResult.Failed(e)
} catch (e: IllegalArgumentException) {
    OpenUrlResult.Failed(e)
}
