package net.sigmabeta.sage.ui.strings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import net.sigmabeta.sage.ui.MapStringProvider
import net.sigmabeta.sage.ui.SageStringId
import net.sigmabeta.sage.ui.StringProvider
import net.sigmabeta.sage.ui.loadStringTable
import net.sigmabeta.sage.ui.stringResourceKey
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.stringResource

/**
 * Loads a table mapping every id in [ids] to its Compose string resource in [resources].
 *
 * The resource key is the id's [stringResourceKey] (its lowercased enum name). A key absent from
 * [resources] fails naming both the id and the key, so an id whose `strings.xml` entry is missing
 * stops startup in one obvious place. Hand the table to [MapStringProvider] for synchronous
 * lookups from non-composable code.
 */
suspend fun loadStringTable(
    ids: Collection<SageStringId>,
    resources: Map<String, StringResource>,
): Map<SageStringId, String> =
    loadStringTable(ids) { id -> getString(resourceFor(id, resources)) }

/**
 * Builds a [StringProvider] over [ids] from Compose string resources during composition.
 *
 * Reads each id through the composable [stringResource] API, keyed by its
 * [stringResourceKey]; the provider is remembered while the resolved text is unchanged. A key
 * absent from [resources] fails composition naming the id and key. An id outside [ids] is handed to
 * [onMissing], which by default fails naming the id (see [MapStringProvider]).
 *
 * For an explicit id-to-resource mapping, use the [lookup] overload with a `stringResource(...)`
 * call inside its lambda.
 */
@Composable
fun rememberStringProvider(
    ids: Collection<SageStringId>,
    resources: Map<String, StringResource>,
    onMissing: (SageStringId) -> String = { id -> error("No string mapping for $id") },
): StringProvider =
    rememberStringProvider(ids, onMissing) { id ->
        stringResource(resourceFor(id, resources))
    }

/**
 * Builds a [StringProvider] over [ids] whose text is read during composition by [lookup].
 *
 * Use it when the caller maps ids to resources itself (for example, an explicit id-to-resource
 * table) or builds text in composition without a resource map. A [lookup] call receives each id
 * once per composition that changes the text; the provider is remembered while the text and
 * [onMissing] stay equal. An id outside [ids] is handed to [onMissing], which by default fails
 * naming the id (see [MapStringProvider]).
 */
@Composable
fun rememberStringProvider(
    ids: Collection<SageStringId>,
    onMissing: (SageStringId) -> String = { id -> error("No string mapping for $id") },
    lookup: @Composable (SageStringId) -> String,
): StringProvider {
    val strings: Map<SageStringId, String> = buildMap {
        for (id in ids) {
            put(id, lookup(id))
        }
    }
    return remember(strings, onMissing) {
        MapStringProvider(strings, onMissing)
    }
}

private fun resourceFor(id: SageStringId, resources: Map<String, StringResource>): StringResource {
    val key = id.stringResourceKey()
    return resources[key]
        ?: error("No Compose string resource for $id (looked up key \"$key\")")
}
