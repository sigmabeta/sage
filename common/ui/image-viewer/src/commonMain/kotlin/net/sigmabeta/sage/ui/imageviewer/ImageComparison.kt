package net.sigmabeta.sage.ui.imageviewer

import androidx.compose.material3.ColorScheme
import androidx.compose.runtime.Immutable
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.unit.DpRect
import kotlinx.collections.immutable.ImmutableList
import net.sigmabeta.sage.appcomm.SageAction
import net.sigmabeta.sage.images.SourceInfo

/**
 * Two versions of an image in an [ImageCompare]. Both are drawn at the same scale from the same top left corner.
 *
 * @property key identifies the comparison across changes to the list, and is saved, so it must be saveable: a
 *   Long, an Int or a String. Unique in the list. The images can change under it, such as to those of a dark theme.
 * @property before the old version; null when the image was added.
 * @property after the new version; null when the image was removed. Never both null.
 * @property changedAreas what differs, in dp of the image from its top left corner, the same for both versions. Each
 *   is framed and zoomed to as it is, so join those that lie close together.
 * @property description what accessibility services call the two while both are shown.
 * @property announcement what they say when it becomes the current comparison: its name and position.
 * @property colorScheme matches the image rather than the app: the ground around it, the frames of the
 *   highlight, and what is drawn in its place while it loads or when it failed.
 */
@Immutable
data class ImageComparison(
    val key: Any,
    val before: ComparedImage?,
    val after: ComparedImage?,
    val changedAreas: ImmutableList<DpRect>,
    val description: String,
    val announcement: String,
    val colorScheme: ColorScheme,
) {
    init {
        require(before != null || after != null) { "A comparison needs at least one image" }
    }

    internal val isOfTwo: Boolean get() = before != null && after != null

    internal fun image(side: CompareShow): ComparedImage? = when (side) {
        CompareShow.BEFORE -> before
        CompareShow.AFTER -> after
        CompareShow.BOTH -> null
    }
}

/**
 * One version of the image.
 *
 * @property source what SAGE's image loader loads, at its original size.
 * @property widthDp its width where one of its dp is one of the display's.
 * @property heightDp the same for its height.
 * @property description what accessibility services call it while it is shown alone.
 */
@Immutable
data class ComparedImage(val source: SourceInfo, val widthDp: Float, val heightDp: Float, val description: String) {
    init {
        require(widthDp > 0f && heightDp > 0f) { "The size must be positive, was $widthDp x $heightDp" }
    }

    internal val size: Size get() = Size(widthDp, heightDp)
}

/** Which version an [ImageCompare] shows. */
enum class CompareShow { BEFORE, AFTER, BOTH }

/**
 * The comparison's own texts, from the app's string table. [before], [after] and [both] name what is shown, and are
 * announced after a flip; [showBefore] and [showAfter] say what a tap on the image does.
 */
@Immutable
data class ImageCompareText(
    val back: String,
    val previous: String,
    val next: String,
    val before: String,
    val after: String,
    val both: String,
    val highlight: String,
    val zoomToChange: String,
    val showBefore: String,
    val showAfter: String,
    val failed: String,
    val retry: String,
)

/**
 * A choice of the app's own beside the comparison's controls, such as the size of the screen that is compared.
 *
 * @property text what its button says, such as the name of the selected option.
 * @property description what accessibility services call it, together with the current [text], such as "Size,
 *   Standard".
 * @property key chooses the next option, and with Shift the previous one; null for no key.
 */
@Immutable
data class ComparePicker(
    val id: String,
    val text: String,
    val description: String,
    val options: ImmutableList<ComparePickerOption>,
    val selectedId: String,
    val key: Key? = null,
) {
    /** The option [step] after the selected one, if there is one. */
    internal fun optionAfter(step: Int): ComparePickerOption? {
        val selected = options.indexOfFirst { it.id == selectedId }
        return if (selected < 0) null else options.getOrNull(selected + step)
    }
}

/** One option of a [ComparePicker]. */
@Immutable
data class ComparePickerOption(val id: String, val name: String, val caption: String = "")

/**
 * What the reader did in the comparison. It has already acted on each but [PickerSelected], which the app does:
 * the others are for what the app keeps itself, such as the address or Telemetry. Leaving is
 * [SageAction.DeviceBack], which is the app's too.
 */
sealed class ImageCompareAction : SageAction() {
    /** Another comparison is the current one. */
    data class CurrentChanged(val key: Any) : ImageCompareAction()

    /** The reader chose what to show, or went on to another comparison, where the old version becomes the new. */
    data class ShowChanged(val show: CompareShow) : ImageCompareAction()

    /** The frames around what changed were switched on or off. */
    data class HighlightToggled(val isOn: Boolean) : ImageCompareAction()

    /** The reader zoomed to a changed area. */
    data class ZoomedToChange(val key: Any) : ImageCompareAction()

    /** The reader chose an option of a [ComparePicker]. The app gives the comparison new items and pickers. */
    data class PickerSelected(val pickerId: String, val optionId: String) : ImageCompareAction()

    /** An image that failed is being loaded again. */
    data class Retry(val key: Any) : ImageCompareAction()
}
