package net.sigmabeta.sage.images.coil

import coil3.map.Mapper
import coil3.request.Options
import coil3.size.Dimension
import coil3.size.Size

/**
 * Turns a server's relative image path into a full address under [baseUrl], with a `size` parameter
 * when the server has [sizeBuckets] (in pixels, in any order) to resize to.
 *
 * Only the browser loader uses it. It is common code so that its tests run on the JVM: the Node test
 * runner cannot load this module's Skiko.
 */
internal class ServerPathMapper(baseUrl: String, sizeBuckets: List<Int>) : Mapper<String, String> {
    private val base = baseUrl.trimEnd('/')
    private val buckets = sizeBuckets.sorted()

    override fun map(data: String, options: Options): String? = addressOf(data, options.size)

    /** The full address of [path] for a request of [size], or `null` when it is already an address. */
    fun addressOf(path: String, size: Size): String? {
        if (ABSOLUTE_PREFIXES.any(path::startsWith)) return null
        val address = "$base/${path.trimStart('/')}"
        val separator = if ('?' in path) '&' else '?'
        return bucketFor(size)?.let { "$address${separator}size=$it" } ?: address
    }

    private fun bucketFor(size: Size): Int? {
        val largest = maxOf(size.width.pixels(), size.height.pixels())
        if (largest <= 0) return null
        return buckets.firstOrNull { it >= largest } ?: buckets.lastOrNull()
    }

    private fun Dimension.pixels(): Int = (this as? Dimension.Pixels)?.px ?: 0

    private companion object {
        val ABSOLUTE_PREFIXES = listOf("http://", "https://", "data:")
    }
}
