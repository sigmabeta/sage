package net.sigmabeta.sage.server

/**
 * Decides whether a request path names a file rather than an app route. A path that is an asset
 * and is not in the bundle is a real 404; any other path that is not in the bundle gets the shell.
 *
 * [isAsset] receives the decoded path relative to the bundle root, segments joined with `/`, with
 * no leading slash, and never empty.
 */
fun interface AssetRule {
    fun isAsset(path: String): Boolean
}

/** Ready-made [AssetRule]s. Rules combine with [any]. */
object AssetRules {
    /**
     * Paths whose last segment ends in one of [extensions], compared without case and without the
     * dot. A dot elsewhere in a path is not an extension, so a content id like `v1.2.3` stays an
     * app route unless `3` is listed.
     */
    fun extensions(vararg extensions: String): AssetRule {
        val known = extensions.map { it.trimStart('.').lowercase() }.toSet()
        return AssetRule { path ->
            path.substringAfterLast('/').substringAfterLast('.', "").lowercase() in known
        }
    }

    /** Paths equal to, or below, any of the top-level [directories]. */
    fun directories(vararg directories: String): AssetRule {
        val known = directories.map { it.trim('/') }.toSet()
        return AssetRule { path -> path.substringBefore('/') in known }
    }

    /** A path is an asset when any of [rules] says so. */
    fun any(vararg rules: AssetRule): AssetRule = AssetRule { path -> rules.any { it.isAsset(path) } }
}
