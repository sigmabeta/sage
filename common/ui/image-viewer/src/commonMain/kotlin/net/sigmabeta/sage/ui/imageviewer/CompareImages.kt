package net.sigmabeta.sage.ui.imageviewer

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import net.sigmabeta.sage.images.SourceInfo

/** The images of the current comparison and its neighbours, as far as they have loaded. */
internal class CompareImages {
    /** Whether generated pictures are drawn instead, which are always there. */
    var areFake: Boolean by mutableStateOf(false)

    private val loads = mutableStateMapOf<ImageId, Load>()

    /** How often each image was asked for again. */
    private val attempts = mutableStateMapOf<ImageId, Int>()

    /** How far [item]'s image on [side] has got. Never another source's, which the key could have had before. */
    fun of(item: ImageComparison, side: CompareShow): ViewerImage {
        val load = loads[ImageId(item.key, side)]?.takeIf { it.source == item.image(side)?.source }
        return load?.image ?: ViewerImage.Loading(standIn = null)
    }

    fun isLoaded(item: ImageComparison, side: CompareShow): Boolean = areFake || of(item, side) is ViewerImage.Loaded

    /**
     * The pixels [item]'s images have for each dp: the fewer of the two, so that both are always drawn the same way.
     * One until an image has loaded.
     */
    fun pixelsPerDp(item: ImageComparison): Float = listOfNotNull(
        pixelsPerDp(item, CompareShow.BEFORE),
        pixelsPerDp(item, CompareShow.AFTER),
    ).minOrNull() ?: 1f

    private fun pixelsPerDp(item: ImageComparison, side: CompareShow): Float? {
        val loaded = of(item, side) as? ViewerImage.Loaded
        val width = item.image(side)?.widthDp ?: 1f
        return loaded?.let { it.image.width / width }?.takeIf { it > 0f }
    }

    fun retry(item: ImageComparison, side: CompareShow) {
        val id = ImageId(item.key, side)
        attempts[id] = (attempts[id] ?: 0) + 1
    }

    /** Loads both images of each of [items], and holds them for as long as the item is among them. */
    @Composable
    fun Load(items: List<ImageComparison>) {
        for (item in items) {
            key(item.key) {
                item.before?.let { LoadImage(ImageId(item.key, CompareShow.BEFORE), it.source) }
                item.after?.let { LoadImage(ImageId(item.key, CompareShow.AFTER), it.source) }
            }
        }
    }

    @Composable
    private fun LoadImage(id: ImageId, source: SourceInfo) {
        val image = rememberViewerImage(source, attempts[id] ?: 0)
        DisposableEffect(id, source, image) {
            loads[id] = Load(source, image)
            onDispose { loads.remove(id) }
        }
    }

    private data class ImageId(val key: Any, val side: CompareShow)

    private class Load(val source: SourceInfo, val image: ViewerImage)
}
