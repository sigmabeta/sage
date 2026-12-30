package net.sigmabeta.sage.ui.composables

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import net.sigmabeta.sage.appcomm.ActionSink
import net.sigmabeta.sage.components.ListModel
import net.sigmabeta.sage.images.SourceInfo
import net.sigmabeta.sage.ui.Icon
import net.sigmabeta.sage.ui.StringProvider

/**
 * One renderer, with the same signature [net.sigmabeta.sage.ui.composables.ListModel.Content] (and
 * `ListScreen`/`GridScreen`'s `itemContent`) takes.
 */
typealias ListModelContent =
    @Composable (model: ListModel, sink: ActionSink, debug: Boolean, modifier: Modifier, padding: PaddingValues) -> Unit

/**
 * Draws one image in place of the suite's Coil-backed default, filling the [Modifier] it is handed.
 */
typealias SageImageContent =
    @Composable (
        sourceInfo: SourceInfo,
        imagePlaceholder: Icon,
        contentDescription: String?,
        modifier: Modifier,
    ) -> Unit

/**
 * The tunable look of the built-in renderers.
 *
 * Each token has a default that reproduces the renderers' historical pixels exactly, so an app that
 * makes no change keeps the SAGE default. Tune them through [SageRenderers].
 */
@Immutable
data class SageRendererStyle(
    /** [net.sigmabeta.sage.ui.composables.GridImage]'s cell corner (its `ElevatedRoundRect` radius). */
    val gridCellCornerRadius: Dp = 16.dp,

    /**
     * [net.sigmabeta.sage.ui.composables.WideItem]'s thumbnail corner and shared-transition clip,
     * and [net.sigmabeta.sage.ui.composables.StatusCard]'s card corner.
     */
    val wideItemCornerRadius: Dp = 8.dp,

    /** The hero's corner: the shape every destination's artwork returns to. */
    val heroCornerRadius: Dp = 16.dp,

    /** The vertical rhythm between stacked rows (wide items, status cards, notif placeholders). */
    val itemVerticalSpacing: Dp = 4.dp,

    /**
     * The shadow elevation under [net.sigmabeta.sage.ui.composables.WideItem] and its placeholder,
     * and [net.sigmabeta.sage.ui.composables.StatusCard].
     */
    val cardElevation: Dp = 4.dp,

    /**
     * The tallest [net.sigmabeta.sage.ui.composables.HeroImage] (and its loading placeholder) may
     * be. The hero keeps its ratio and is centered once the cap makes it narrower than the line.
     * `null` = no cap: the hero fills the available width.
     */
    val heroMaxHeight: Dp? = null,
)

/**
 * The single customisation point for SAGE's shared renderer suite.
 *
 * Install it (and the [StringProvider] the renderers read accessibility labels from) with
 * [ProvideSageRenderers], which publishes both locals at once.
 */
@Immutable
class SageRenderers(
    /** The [SageRendererStyle] the built-in renderers read their look from. */
    val style: SageRendererStyle = SageRendererStyle(),

    /**
     * App renderers, consulted before the built-ins. Return `null` to fall through. Use it both for
     * app-owned [ListModel] subclasses and to replace a built-in renderer.
     */
    val contentFor: (ListModel) -> ListModelContent? = { null },

    /**
     * Inspection-mode stand-in art (see the renderer suite's `FakeImage`). `null` = SAGE's default
     * deterministic gradient seeded by the source.
     */
    val previewImage: (@Composable (sourceInfo: SourceInfo, modifier: Modifier) -> Unit)? = null,

    /**
     * App image drawing, consulted by `CrossfadeImage` for every source it would otherwise load
     * through Coil. Return `null` to fall through. Use it for a source type that needs more than a
     * plain cropped bitmap, such as a PDF page that must be sized and tinted.
     *
     * A renderer returned here owns the label: `CrossfadeImage` puts no `contentDescription` and no
     * image role on its container for that source, so the composable must apply the
     * `contentDescription` it is handed in every state it draws — including its own loading and
     * error states. `PlaceHolderImage` and `ErrorImage` are public for exactly that, and both take
     * the description as a parameter.
     */
    val imageContentFor: (SourceInfo) -> SageImageContent? = { null },

    /**
     * App bundled monochrome glyphs, looked up by key through `IconNameValueListItem` and
     * `StatusCard` for a `RowGlyph.App`. Return `null` to fall through: an unresolved key draws an
     * initial made from the key's first letter. The glyph is tinted like a SAGE icon and has no
     * description of its own.
     */
    val appGlyphFor: (key: String) -> ImageVector? = { null },

    /**
     * Enables the list-item debug overlay: a translucent tint in a colour chosen by the row type, a
     * full-opacity solid border in the same colour, and a name in small grey text at the bottom
     * centre. Built-in rows show their composable's name; rows drawn by [contentFor] show their
     * model type's name, through the modifier the app renderer is handed. Defaults to `false`,
     * which paints nothing and keeps the renderers pixel-identical to their default look.
     */
    val showListItemDebugOverlay: Boolean = false,
)

/** The active [SageRenderers], read by [net.sigmabeta.sage.ui.composables.ListModel.Content]. */
val LocalSageRenderers = staticCompositionLocalOf { SageRenderers() }

/**
 * Installs both locals the renderers read: [LocalSageStringProvider] from [stringProvider] and
 * [LocalSageRenderers] from [renderers].
 */
@Composable
fun ProvideSageRenderers(
    stringProvider: StringProvider,
    renderers: SageRenderers = SageRenderers(),
    content: @Composable () -> Unit,
) {
    CompositionLocalProvider(
        LocalSageStringProvider provides stringProvider,
        LocalSageRenderers provides renderers,
        content = content,
    )
}
