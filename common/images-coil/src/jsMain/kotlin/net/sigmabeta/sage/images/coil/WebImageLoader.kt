package net.sigmabeta.sage.images.coil

import coil3.ImageLoader
import coil3.PlatformContext
import coil3.network.ktor3.KtorNetworkFetcherFactory
import coil3.util.Logger
import io.ktor.client.HttpClient

/**
 * Coil [ImageLoader] for a browser app whose server hands it relative image paths.
 *
 * Coil's own loader has no fetcher for `http(s)` addresses in the browser, so every image request
 * fails there. This one fetches them with [httpClient], and puts [baseUrl] in front of a relative path
 * such as `/api/covers/42`. `http(s)` and `data:` addresses are requested as they are.
 *
 * [sizeBuckets] are the pixel sizes the server can resize an image to. With any, a relative path also
 * asks for `size=<pixels>`: the smallest bucket that covers the request, or the largest if none does. A
 * request with no pixel size asks for none, and gets the original.
 *
 * [logger] is the app's choice, usually a [HatchetCoilLogger]. Coil reports each failed load to it, so
 * an app that doesn't count a missing picture as an error passes one that keeps it out of its analytics.
 */
fun buildWebImageLoader(
    context: PlatformContext,
    baseUrl: String,
    logger: Logger,
    httpClient: () -> HttpClient,
    sizeBuckets: List<Int> = emptyList(),
): ImageLoader =
    ImageLoader.Builder(context)
        .components {
            add(ServerPathMapper(baseUrl, sizeBuckets))
            add(KtorNetworkFetcherFactory(httpClient = httpClient))
        }
        .logger(logger)
        .build()
