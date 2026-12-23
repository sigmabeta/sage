package net.sigmabeta.sage.ui.composables

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import net.sigmabeta.sage.ui.composables.subs.TintedText

/**
 * Text that crossfades in place when [text] changes.
 *
 * By default it uses Compose's own fades and size animation, which ignore [LocalAnimationScale].
 *
 * @param animationScale When supplied (normally `LocalAnimationScale.current`), the change uses
 *   SAGE's shared fades and slide spring at that scale, and only the current text is in the
 *   semantics tree while the outgoing one fades.
 */
@Composable
fun CrossfadeText(
    text: String,
    modifier: Modifier = Modifier,
    textModifier: Modifier = Modifier,
    color: Color = Color.Unspecified,
    style: TextStyle = LocalTextStyle.current,
    fontWeight: FontWeight? = null,
    maxLines: Int = Int.MAX_VALUE,
    overflow: TextOverflow = TextOverflow.Clip,
    textAlign: TextAlign? = null,
    // AnimatedContent (not Crossfade) so both the outgoing and incoming text stay aligned to this
    // anchor while the container resizes. Crossfade pins both layers to the container's top-start,
    // which makes centered text render flush-left mid-animation when the two strings differ in width.
    contentAlignment: Alignment = Alignment.TopStart,
    animationScale: Float? = null,
) {
    CrossfadingContent(
        text = text,
        modifier = modifier,
        textModifier = textModifier,
        contentAlignment = contentAlignment,
        animationScale = animationScale,
        clipToSize = true,
    ) { current, currentModifier ->
        Text(
            text = current,
            color = color,
            style = style,
            fontWeight = fontWeight,
            maxLines = maxLines,
            overflow = overflow,
            textAlign = textAlign,
            modifier = currentModifier,
        )
    }
}

/**
 * [CrossfadeText] with a scaled transition, in a colour that can animate too.
 *
 * @param animatedColor Read only while drawing, so a colour animation does not recompose the text.
 * @param clipToSize Whether the texts are cut off at the animating size. Without it, a text that is
 *   still wider than that size is drawn past it.
 */
@Composable
internal fun CrossfadeText(
    text: String,
    animatedColor: State<Color>,
    animationScale: Float,
    clipToSize: Boolean,
    style: TextStyle,
    modifier: Modifier = Modifier,
    maxLines: Int = Int.MAX_VALUE,
    overflow: TextOverflow = TextOverflow.Clip,
    contentAlignment: Alignment = Alignment.TopStart,
) {
    CrossfadingContent(
        text = text,
        modifier = modifier,
        textModifier = Modifier,
        contentAlignment = contentAlignment,
        animationScale = animationScale,
        clipToSize = clipToSize,
    ) { current, currentModifier ->
        TintedText(
            text = current,
            color = animatedColor,
            style = style,
            maxLines = maxLines,
            overflow = overflow,
            modifier = currentModifier,
        )
    }
}

/** The transition both overloads share; [content] draws one text with the modifier it is given. */
@Composable
private fun CrossfadingContent(
    text: String,
    modifier: Modifier,
    textModifier: Modifier,
    contentAlignment: Alignment,
    animationScale: Float?,
    clipToSize: Boolean,
    content: @Composable (current: String, modifier: Modifier) -> Unit,
) {
    AnimatedContent(
        targetState = text,
        modifier = modifier,
        transitionSpec = {
            if (animationScale == null) fadeIn() togetherWith fadeOut() else scaledCrossfade(animationScale, clipToSize)
        },
        contentAlignment = contentAlignment,
        label = "CrossfadeText",
    ) { current ->
        val currentModifier = if (animationScale != null && current != text) {
            textModifier.clearAndSetSemantics { }
        } else {
            textModifier
        }
        content(current, currentModifier)
    }
}

private fun scaledCrossfade(animationScale: Float, clipToSize: Boolean): ContentTransform {
    val fades = fadeIn(tween(scaledMillis(BASE_FADE_IN_MILLIS, animationScale))) togetherWith
        fadeOut(tween(scaledMillis(BASE_FADE_OUT_MILLIS, animationScale)))
    return ContentTransform(
        targetContentEnter = fades.targetContentEnter,
        initialContentExit = fades.initialContentExit,
        sizeTransform = SizeTransform(clip = clipToSize) { _, _ ->
            spring(
                stiffness = scaledStiffness(BASE_SLIDE_STIFFNESS, animationScale),
                visibilityThreshold = IntSize.VisibilityThreshold,
            )
        },
    )
}
