package net.sigmabeta.sage.images.coil

import coil3.size.Dimension
import coil3.size.Size
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ServerPathMapperTest {
    private val plain = ServerPathMapper(BASE, sizeBuckets = emptyList())
    private val resizing = ServerPathMapper(BASE, sizeBuckets = listOf(192, 384, 512, 784))

    @Test
    fun aRelativePathGetsTheBaseWithExactlyOneSlashBetween() {
        listOf(BASE, "$BASE/").forEach { base ->
            listOf("/api/covers/42", "api/covers/42").forEach { path ->
                assertEquals(
                    "https://music.example/api/covers/42",
                    ServerPathMapper(base, emptyList()).addressOf(path, Size(100, 100)),
                    "$base + $path",
                )
            }
        }
    }

    @Test
    fun aBaseWithAPathKeepsIt() {
        assertEquals(
            "https://music.example/app/covers/42",
            ServerPathMapper("https://music.example/app/", emptyList()).addressOf("/covers/42", Size.ORIGINAL),
        )
    }

    @Test
    fun absoluteAndDataAddressesAreLeftAloneWithAndWithoutBuckets() {
        listOf(
            "http://other.example/cover.png",
            "https://other.example/cover.png?v=2",
            "data:image/png;base64,AAAA",
        ).forEach { address ->
            assertNull(plain.addressOf(address, Size(100, 100)), address)
            assertNull(resizing.addressOf(address, Size(100, 100)), address)
        }
    }

    @Test
    fun theSizeIsTheSmallestBucketThatCoversTheLargerDimension() {
        listOf(
            Size(1, 1) to 192,
            Size(192, 192) to 192,
            Size(193, 10) to 384,
            Size(10, 500) to 512,
            Size(784, 784) to 784,
        ).forEach { (size, bucket) ->
            assertEquals("$BASE/cover?size=$bucket", resizing.addressOf("/cover", size), "$size")
        }
    }

    @Test
    fun aRequestBiggerThanEveryBucketAsksForTheLargest() {
        assertEquals("$BASE/cover?size=784", resizing.addressOf("/cover", Size(2_000, 100)))
    }

    @Test
    fun theBucketsMayComeInAnyOrder() {
        val shuffled = ServerPathMapper(BASE, sizeBuckets = listOf(512, 192, 784, 384))
        assertEquals("$BASE/cover?size=384", shuffled.addressOf("/cover", Size(200, 200)))
        assertEquals("$BASE/cover?size=784", shuffled.addressOf("/cover", Size(900, 900)))
    }

    @Test
    fun theSizeJoinsAnExistingQuery() {
        assertEquals("$BASE/cover?v=2&size=192", resizing.addressOf("/cover?v=2", Size(100, 100)))
        assertEquals("$BASE/cover?v=2", plain.addressOf("/cover?v=2", Size(100, 100)))
    }

    @Test
    fun aRequestWithNoPixelSizeAsksForNoSize() {
        assertEquals("$BASE/cover", resizing.addressOf("/cover", Size.ORIGINAL))
    }

    @Test
    fun oneKnownDimensionIsEnoughToPickABucket() {
        assertEquals("$BASE/cover?size=384", resizing.addressOf("/cover", Size(300, Dimension.Undefined)))
    }

    private companion object {
        const val BASE = "https://music.example"
    }
}
