package net.sigmabeta.sage.testing.screenshot

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import net.sigmabeta.sage.ui.SageStringId
import net.sigmabeta.sage.ui.StringProvider
import net.sigmabeta.sage.ui.hasClasspathResource
import net.sigmabeta.sage.ui.previewStringProvider
import org.jetbrains.compose.resources.ExperimentalResourceApi
import org.jetbrains.compose.resources.LocalResourceReader

/**
 * A [StringProvider] for a preview or screenshot test that reads an app's Compose string resources.
 *
 * If [probePath] (one resource that ships with the strings) is on the classpath, each id in [ids] is
 * read through [lookup], called with [ClasspathResourceReader] as the `LocalResourceReader` so a
 * `stringResource` call inside it works without an Android `Context`. If not, as in an IDE preview
 * whose classloader hides the app's resources, [lookup] is never called and each id shows its own
 * name. The probe runs once per [probePath].
 *
 * Typical use, in an app's own `rememberXStringProvider()`:
 * ```kotlin
 * rememberPreviewStringProvider(PROBE, AppStringId.entries) { id ->
 *     stringResource(Res.allStringResources.getValue(id.name.lowercase()))
 * }
 * ```
 */
@OptIn(ExperimentalResourceApi::class)
@Composable
fun rememberPreviewStringProvider(
    probePath: String,
    ids: Collection<SageStringId>,
    lookup: @Composable (SageStringId) -> String,
): StringProvider {
    val classLoader = ClasspathResourceReader::class.java.classLoader
    val reachable = remember(probePath) { hasClasspathResource(probePath, classLoader) }
    if (!reachable) {
        return remember(ids) { previewStringProvider(probePath, ids, classLoader) { error("never called") } }
    }

    var provider: StringProvider? = null
    CompositionLocalProvider(LocalResourceReader provides ClasspathResourceReader) {
        provider = previewStringProvider(probePath, ids, classLoader) { lookup(it) }
    }
    return checkNotNull(provider)
}
