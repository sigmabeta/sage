package net.sigmabeta.sage.images.coil

import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.platform.registerSkikoComposeImplementation
import coil3.PlatformContext
import coil3.decode.DataSource
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import kotlinx.coroutines.test.runTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull

class GeneratedImageLoadingTest {
    private val context = PlatformContext.INSTANCE

    /** Compose does this itself once it shows a window; a test that draws without one has to. */
    @OptIn(InternalComposeUiApi::class)
    @BeforeTest
    fun registerSkiko() = registerSkikoComposeImplementation()

    private suspend fun load(loader: coil3.ImageLoader, url: String): SuccessResult {
        val result = loader.execute(ImageRequest.Builder(context).data(url).build())
        return assertIs<SuccessResult>(result)
    }

    @Test
    fun aGeneratedUrlLoadsAtTheRequestedSize() = runTest {
        val loader = generatedImageLoader(context)
        val result = load(loader, GeneratedImageFetcher.urlFor("cover/42", width = 30, height = 20))
        assertEquals(30, result.image.width)
        assertEquals(20, result.image.height)
    }

    @Test
    fun aRepeatedRequestIsServedFromTheMemoryCache() = runTest {
        val loader = generatedImageLoader(context)
        val url = GeneratedImageFetcher.urlFor("cover/42", width = 30, height = 20)
        val first = load(loader, url)
        val second = load(loader, url)
        assertNotEquals(DataSource.MEMORY_CACHE, first.dataSource)
        assertEquals(DataSource.MEMORY_CACHE, second.dataSource)
        assertEquals(first.memoryCacheKey, second.memoryCacheKey)
    }

    @Test
    fun sizeAndSeedEachGetTheirOwnCacheEntry() = runTest {
        val loader = generatedImageLoader(context)
        val base = load(loader, GeneratedImageFetcher.urlFor("cover/42", width = 30, height = 20))
        val otherSize = load(loader, GeneratedImageFetcher.urlFor("cover/42", width = 31, height = 20))
        val otherSeed = load(loader, GeneratedImageFetcher.urlFor("cover/43", width = 30, height = 20))
        assertNotNull(base.memoryCacheKey)
        assertNotEquals(base.memoryCacheKey, otherSize.memoryCacheKey)
        assertNotEquals(base.memoryCacheKey, otherSeed.memoryCacheKey)
        assertNotEquals(DataSource.MEMORY_CACHE, otherSize.dataSource)
        assertNotEquals(DataSource.MEMORY_CACHE, otherSeed.dataSource)
    }

    @Test
    fun theFetcherHandsCoilAReadyMadeImage() = runTest {
        val result = GeneratedImageFetcher("cover/42", width = 12, height = 9).fetch()
        val image = assertIs<coil3.fetch.ImageFetchResult>(result)
        assertEquals(DataSource.MEMORY, image.dataSource)
        assertEquals(false, image.isSampled)
        assertEquals(12, image.image.width)
        assertEquals(9, image.image.height)
    }
}
