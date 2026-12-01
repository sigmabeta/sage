package net.sigmabeta.sage.testing.screenshot

import org.jetbrains.compose.resources.ExperimentalResourceApi
import org.jetbrains.compose.resources.MissingResourceException
import org.jetbrains.compose.resources.ResourceReader
import java.io.InputStream

/**
 * A [ResourceReader] that reads Compose resources from the JVM classpath, with no Android `Context`:
 * the form packaged `composeResources` files take on a Paparazzi or unit-test classpath, where the
 * default Android reader has no `Context` and fails.
 *
 * Provide it as `LocalResourceReader` around the calls that read resources. A path that is not on the
 * classpath is a [MissingResourceException]. A part that runs past the end of the resource is padded
 * with zero bytes to the size asked for.
 */
@OptIn(ExperimentalResourceApi::class)
object ClasspathResourceReader : ResourceReader {
    override suspend fun read(path: String): ByteArray = open(path).use { it.readBytes() }

    override suspend fun readPart(path: String, offset: Long, size: Long): ByteArray =
        open(path).use { input ->
            skipFully(input, offset)
            val result = ByteArray(size.toInt())
            var read = 0
            while (read < result.size) {
                val count = input.read(result, read, result.size - read)
                if (count <= 0) break
                read += count
            }
            result
        }

    override fun getUri(path: String): String =
        loader().getResource(path)?.toURI()?.toString() ?: throw MissingResourceException(path)

    private fun skipFully(input: InputStream, count: Long) {
        var skipped = 0L
        while (skipped < count) {
            val step = input.skip(count - skipped)
            if (step <= 0L) break
            skipped += step
        }
    }

    private fun open(path: String): InputStream =
        loader().getResourceAsStream(path) ?: throw MissingResourceException(path)

    private fun loader(): ClassLoader =
        javaClass.classLoader ?: error("No classloader available for Compose resource reading")
}
