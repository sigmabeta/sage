package net.sigmabeta.sage.testing

import net.sigmabeta.sage.ui.SageStringId
import net.sigmabeta.sage.ui.StringProvider

/**
 * Asserts that [provider] resolves every id in [ids] to non-blank text.
 *
 * All uncovered ids are collected into one failure message, naming each id and what went wrong:
 * the text was blank, or the provider threw (with the exception's message). An id whose provider
 * call throws is uncovered even when [allowEmpty] is true; [allowEmpty] only permits an empty or
 * whitespace-only string as intentional copy.
 */
@Suppress("TooGenericExceptionCaught") // a provider may fail with any app exception; report it with the id
fun assertStringTableCovers(
    provider: StringProvider,
    ids: Collection<SageStringId>,
    allowEmpty: Boolean = false,
) {
    val idsList = ids.toList()
    val uncovered = mutableListOf<String>()
    for (id in idsList) {
        val text = try {
            provider.getString(id)
        } catch (failure: Exception) {
            uncovered += "$id (threw: ${failure.message ?: failure.toString()})"
            continue
        }
        if (!allowEmpty && text.isBlank()) {
            uncovered += "$id (blank)"
        }
    }
    if (uncovered.isNotEmpty()) {
        throw AssertionError(
            "String table coverage failed: ${uncovered.size} of ${idsList.size} ids uncovered: " +
                uncovered.joinToString(", "),
        )
    }
}
