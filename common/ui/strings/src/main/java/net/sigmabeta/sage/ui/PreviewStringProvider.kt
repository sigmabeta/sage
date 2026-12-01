package net.sigmabeta.sage.ui

/**
 * Whether [path] can be opened from [classLoader]'s classpath. False when there is no loader.
 *
 * Design-time previews often run under a classloader that doesn't expose an app's packaged string
 * resources, and a lookup there fails mid-composition, where a `try` isn't allowed. Probing once up
 * front lets the caller choose before composing.
 */
fun hasClasspathResource(path: String, classLoader: ClassLoader?): Boolean =
    classLoader?.getResource(path) != null

/**
 * A [StringProvider] for previews and screenshot tests, which can't always reach an app's string
 * resources.
 *
 * If [probePath] (one resource that ships with the strings) is reachable from [classLoader], every
 * id in [ids] is read through [lookup] and an id outside [ids] fails naming it. Otherwise [lookup]
 * is never called and each id in [ids] renders as its own `toString()`, so a preview still renders.
 *
 * Inline, so [lookup] may call composable resource readers when this is called from a composable.
 */
inline fun previewStringProvider(
    probePath: String,
    ids: Collection<SageStringId>,
    classLoader: ClassLoader?,
    lookup: (SageStringId) -> String,
): StringProvider {
    val strings = HashMap<SageStringId, String>()
    if (hasClasspathResource(probePath, classLoader)) {
        for (id in ids) strings[id] = lookup(id)
    } else {
        for (id in ids) strings[id] = id.toString()
    }
    return MapStringProvider(strings)
}
