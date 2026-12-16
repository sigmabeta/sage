package net.sigmabeta.sage.ui

/**
 * The default Compose-resources key for this id: an enum id's lowercased [Enum.name].
 *
 * Compose Multiplatform string resources are named in snake_case in `strings.xml`, the lowercase
 * form of an app's [SageStringId] enum constants. An id that is not an enum has no name to derive
 * a key from, so it fails naming the id rather than guessing.
 */
fun SageStringId.stringResourceKey(): String {
    val enum = this as? Enum<*>
        ?: error("SageStringId $this is not an enum, so it has no default string resource key")
    return enum.name.lowercase()
}

/**
 * Loads a table mapping every id in [ids] to the text [lookup] returns for it.
 *
 * [lookup] may suspend, so a caller can read from Compose resources or another asynchronous source
 * once at startup and hand the resulting table to [MapStringProvider] for the synchronous
 * [StringProvider] calls non-composable code makes. A lookup that fails stops the load with that
 * failure; no partial table is returned. Duplicate ids are looked up for each occurrence and the
 * last value wins.
 *
 * This module stays Compose-free; the Compose-resources convenience overload lives in
 * `:common:ui:string-resources`.
 */
suspend fun loadStringTable(
    ids: Collection<SageStringId>,
    lookup: suspend (SageStringId) -> String,
): Map<SageStringId, String> {
    val table = LinkedHashMap<SageStringId, String>(ids.size)
    for (id in ids) {
        table[id] = lookup(id)
    }
    return table
}
