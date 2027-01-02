package net.sigmabeta.sage.ui.imageviewer

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenuPopup
import androidx.compose.material3.DropdownMenuPopupPositionProvider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlinx.collections.immutable.ImmutableList
import net.sigmabeta.sage.ui.Icon as SageIcon
import net.sigmabeta.sage.ui.vector
import kotlin.math.roundToInt

/** The test tag of an open picker's menu. */
internal const val IMAGE_COMPARE_MENU_TAG = "sage.imageCompare.menu"

/** The pickers side by side, or one below the other when they do not fit. */
@Composable
internal fun PickerRow(
    pickers: ImmutableList<ComparePicker>,
    openId: String?,
    enabled: Boolean,
    controlsTop: Int?,
    focusRequesters: Map<String, FocusRequester>,
    spent: SpentKeys,
    onOpen: (String, Boolean) -> Unit,
    onClose: () -> Unit,
    onChoose: (ComparePicker, ComparePickerOption) -> Unit,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    val natural = pickerNaturalWidths(pickers)
    BoxWithConstraints(modifier) {
        val available = maxWidth
        if (pickerRowWidthPx(natural, density) <= constraints.maxWidth) {
            Row(horizontalArrangement = Arrangement.spacedBy(PICKER_GAP)) {
                pickers.forEachIndexed { index, picker ->
                    PickerButton(
                        picker = picker,
                        isOpen = openId == picker.id,
                        enabled = enabled,
                        controlsTop = controlsTop,
                        width = natural[index],
                        focusRequester = focusRequesters.getValue(picker.id),
                        spent = spent,
                        onOpen = { byKeyboard -> onOpen(picker.id, byKeyboard) },
                        onClose = onClose,
                        onChoose = { option -> onChoose(picker, option) },
                    )
                }
            }
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(PICKER_GAP)) {
                pickers.forEachIndexed { index, picker ->
                    PickerButton(
                        picker = picker,
                        isOpen = openId == picker.id,
                        enabled = enabled,
                        controlsTop = controlsTop,
                        width = natural[index].coerceAtMost(available),
                        focusRequester = focusRequesters.getValue(picker.id),
                        spent = spent,
                        onOpen = { byKeyboard -> onOpen(picker.id, byKeyboard) },
                        onClose = onClose,
                        onChoose = { option -> onChoose(picker, option) },
                    )
                }
            }
        }
    }
}

/** The width each picker needs for its text and its own chrome, before any giving way. */
@Composable
internal fun pickerNaturalWidths(pickers: ImmutableList<ComparePicker>): List<Dp> {
    val style = MaterialTheme.typography.labelLarge
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val chrome = with(density) {
        val padding = PICKER_PADDING.roundToPx() * 2
        val icon = PICKER_ICON.roundToPx()
        val gap = PICKER_GAP_ICON.roundToPx()
        (padding + icon + gap).toDp()
    }
    return pickers.map { picker ->
        val width = measurer.measure(AnnotatedString(picker.text), style = style, maxLines = 1).size.width
        maxOf(PICKER_MIN, with(density) { width.toDp() } + chrome)
    }
}

/** How wide [natural] pickers are side by side, in pixels, with the gaps and each width rounded. */
internal fun pickerRowWidthPx(natural: List<Dp>, density: Density): Int {
    if (natural.isEmpty()) return 0
    val widths = natural.fold(0) { sum, width -> sum + with(density) { width.roundToPx() } }
    return widths + with(density) { PICKER_GAP.roundToPx() } * (natural.size - 1)
}

/** What each picker adds around and beside its text, each rounded to pixels as the layout rounds it. */
private val PICKER_PADDING = 8.dp
private val PICKER_ICON = 20.dp
private val PICKER_GAP_ICON = 2.dp
private val PICKER_GAP = 4.dp
private val PICKER_MIN = 48.dp
private val PICKER_CORNER = 20.dp
private val PICKER_FACE_INSET = 4.dp
private val PICKER_SHAPE = RoundedCornerShape(PICKER_CORNER)
private val MENU_CORNER = 4.dp
private const val MENU_HEIGHT_FRACTION = 0.6f
private const val HALF_TURN = 180f
private const val HALF = 0.5f

@Composable
private fun PickerButton(
    picker: ComparePicker,
    isOpen: Boolean,
    enabled: Boolean,
    controlsTop: Int?,
    width: Dp,
    focusRequester: FocusRequester,
    spent: SpentKeys,
    onOpen: (Boolean) -> Unit,
    onClose: () -> Unit,
    onChoose: (ComparePickerOption) -> Unit,
) {
    var pickerTop by remember { mutableStateOf<Int?>(null) }
    val colors = MaterialTheme.colorScheme
    CompareTooltip(
        text = controlTooltip(picker.description, keyName(picker.key)),
        modifier = Modifier.width(width),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .onGloballyPositioned { pickerTop = it.boundsInWindow().top.roundToInt() }
                .focusRequester(focusRequester)
                .onPreviewKeyEvent { event -> handlePickerKey(event, enabled, isOpen, spent, onOpen) }
                .focusRing(
                    color = colors.secondary,
                    corner = PICKER_CORNER - FOCUS_RING_INSET,
                    insetY = FOCUS_RING_INSET + PICKER_FACE_INSET,
                )
                .clip(PICKER_SHAPE)
                .clickable(
                    enabled = enabled,
                    role = Role.DropdownList,
                    onClick = { onOpen(false) },
                )
                .semantics { contentDescription = "${picker.description}, ${picker.text}" },
            contentAlignment = Alignment.CenterStart,
        ) {
            PickerFace(picker, isOpen, enabled)
            if (isOpen) {
                PickerMenu(picker, controlsTop, pickerTop, spent, onClose, onChoose)
            }
        }
    }
}

private fun handlePickerKey(
    event: KeyEvent,
    enabled: Boolean,
    isOpen: Boolean,
    spent: SpentKeys,
    onOpen: (Boolean) -> Unit,
): Boolean {
    val isDown = event.type == KeyEventType.KeyDown
    val isOpenKey = event.key == Key.Enter || event.key == Key.NumPadEnter || event.key == Key.Spacebar
    return when {
        spent.swallow(event.key, isDown) -> true

        !enabled || !isOpenKey -> false

        else -> {
            if (isDown && !isOpen) {
                spent.spend(event.key)
                onOpen(true)
            }
            true
        }
    }
}

@Composable
private fun PickerFace(picker: ComparePicker, isOpen: Boolean, enabled: Boolean) {
    val colors = MaterialTheme.colorScheme
    val contentColor = if (enabled) colors.primary else colors.onSurface.copy(alpha = 0.38f)
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(PICKER_GAP_ICON),
        modifier = Modifier
            .fillMaxWidth()
            .clearAndSetSemantics { }
            .heightIn(min = 40.dp)
            .clip(PICKER_SHAPE)
            .background(if (isOpen) colors.primary.copy(alpha = 0.12f) else Color.Transparent)
            .padding(horizontal = PICKER_PADDING, vertical = 4.dp),
    ) {
        Text(
            text = picker.text,
            style = MaterialTheme.typography.labelLarge,
            color = contentColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Icon(
            imageVector = SageIcon.Caret.vector(),
            contentDescription = null,
            tint = contentColor,
            modifier = Modifier.size(PICKER_ICON).rotate(if (isOpen) HALF_TURN else 0f),
        )
    }
}

@Composable
private fun PickerMenu(
    picker: ComparePicker,
    controlsTop: Int?,
    pickerTop: Int?,
    spent: SpentKeys,
    onClose: () -> Unit,
    onChoose: (ComparePickerOption) -> Unit,
) {
    val density = LocalDensity.current
    val windowSize = LocalWindowInfo.current.containerSize
    val maxMenuHeight = with(density) { windowSize.height.toDp() } * MENU_HEIGHT_FRACTION
    val horizontalMargin = with(density) { 8.dp.roundToPx() }
    val verticalMargin = with(density) { 8.dp.roundToPx() }
    val provider = remember(controlsTop, pickerTop, horizontalMargin, verticalMargin) {
        PickerMenuPositionProvider(controlsTop, pickerTop, horizontalMargin, verticalMargin)
    }
    val scrollState = rememberScrollState()
    val optionCount = picker.options.size
    val focusRequesters = remember(picker.id, optionCount) { List(optionCount) { FocusRequester() } }
    val bringIntoViews = remember(picker.id, optionCount) { List(optionCount) { BringIntoViewRequester() } }
    val initialIndex = remember(picker.id, picker.selectedId) {
        picker.options.indexOfFirst { it.id == picker.selectedId }.takeIf { it >= 0 } ?: 0
    }
    var chosenY by remember { mutableStateOf<Float?>(null) }
    val padding = with(density) { 8.dp.toPx() }
    LaunchedEffect(picker.id) {
        withFrameNanos { }
        focusRequesters.getOrNull(initialIndex)?.requestFocus()
    }
    LaunchedEffect(chosenY) {
        val y = chosenY
        if (y != null) {
            withFrameNanos { }
            scrollState.scrollTo((y - padding).roundToInt().coerceIn(0, scrollState.maxValue))
        }
    }
    PickerMenuSurface(
        picker = picker,
        maxMenuHeight = maxMenuHeight,
        provider = provider,
        scrollState = scrollState,
        focusRequesters = focusRequesters,
        bringIntoViews = bringIntoViews,
        initialIndex = initialIndex,
        spent = spent,
        onChosenY = { chosenY = it },
        onClose = onClose,
        onChoose = onChoose,
    )
}

@Composable
private fun PickerMenuSurface(
    picker: ComparePicker,
    maxMenuHeight: Dp,
    provider: DropdownMenuPopupPositionProvider,
    scrollState: ScrollState,
    focusRequesters: List<FocusRequester>,
    bringIntoViews: List<BringIntoViewRequester>,
    initialIndex: Int,
    spent: SpentKeys,
    onChosenY: (Float) -> Unit,
    onClose: () -> Unit,
    onChoose: (ComparePickerOption) -> Unit,
) {
    val focused = remember(picker.id) { mutableStateOf(initialIndex) }
    val moveFocus: (Int) -> Unit = { target ->
        if (picker.options.isNotEmpty()) {
            val next = target.coerceIn(0, picker.options.lastIndex)
            focused.value = next
            focusRequesters.getOrNull(next)?.requestFocus()
        }
    }
    LaunchedEffect(focused.value, picker.id) {
        withFrameNanos { }
        bringIntoViews.getOrNull(focused.value)?.bringIntoView()
    }
    DropdownMenuPopup(
        expanded = true,
        onDismissRequest = onClose,
        popupPositionProvider = provider,
        properties = MenuDefaults.DefaultMenuProperties,
    ) {
        Surface(
            modifier = Modifier
                .testTag(IMAGE_COMPARE_MENU_TAG)
                .widthIn(min = 112.dp, max = 320.dp)
                .heightIn(max = maxMenuHeight)
                .onPreviewKeyEvent { event ->
                    handleMenuKey(
                        event = event,
                        spent = spent,
                        focusedIndex = focused.value,
                        optionCount = picker.options.size,
                        focused = picker.options.getOrNull(focused.value),
                        onMoveFocus = moveFocus,
                        onChoose = onChoose,
                        onClose = onClose,
                    )
                },
            shape = RoundedCornerShape(4.dp),
            color = MaterialTheme.colorScheme.surfaceContainer,
            shadowElevation = 8.dp,
        ) {
            PickerMenuColumn(
                picker = picker,
                scrollState = scrollState,
                focused = focused,
                focusRequesters = focusRequesters,
                bringIntoViews = bringIntoViews,
                onChosenY = onChosenY,
                onChoose = onChoose,
            )
        }
    }
}

@Composable
private fun PickerMenuColumn(
    picker: ComparePicker,
    scrollState: ScrollState,
    focused: MutableState<Int>,
    focusRequesters: List<FocusRequester>,
    bringIntoViews: List<BringIntoViewRequester>,
    onChosenY: (Float) -> Unit,
    onChoose: (ComparePickerOption) -> Unit,
) {
    Column(
        modifier = Modifier
            .verticalScroll(scrollState)
            .padding(vertical = 8.dp)
            .selectableGroup(),
    ) {
        picker.options.forEachIndexed { index, option ->
            val isChosen = option.id == picker.selectedId
            PickerOptionRow(
                option = option,
                isChosen = isChosen,
                onChoose = { onChoose(option) },
                modifier = Modifier
                    .fillMaxWidth()
                    .onFocusChanged { if (it.isFocused) focused.value = index }
                    .focusRequester(focusRequesters[index])
                    .bringIntoViewRequester(bringIntoViews[index])
                    .then(
                        if (isChosen) {
                            Modifier.onGloballyPositioned { onChosenY(it.positionInParent().y) }
                        } else {
                            Modifier
                        },
                    ),
            )
        }
    }
}

private val MENU_MOVE_KEYS = setOf(
    Key.DirectionUp,
    Key.DirectionDown,
    Key.DirectionLeft,
    Key.DirectionRight,
    Key.MoveHome,
    Key.MoveEnd,
)

@Suppress("LongParameterList")
private fun handleMenuKey(
    event: KeyEvent,
    spent: SpentKeys,
    focusedIndex: Int,
    optionCount: Int,
    focused: ComparePickerOption?,
    onMoveFocus: (Int) -> Unit,
    onChoose: (ComparePickerOption) -> Unit,
    onClose: () -> Unit,
): Boolean {
    val isDown = event.type == KeyEventType.KeyDown
    val isChoose = event.key == Key.Enter || event.key == Key.NumPadEnter || event.key == Key.Spacebar
    val isBack = event.key == Key.Escape || event.key == Key.Back
    return when {
        spent.swallow(event.key, isDown) -> true

        event.key in MENU_MOVE_KEYS -> {
            if (isDown && optionCount > 0) {
                val target = when (event.key) {
                    Key.DirectionDown -> (focusedIndex + 1).coerceAtMost(optionCount - 1)
                    Key.DirectionUp -> (focusedIndex - 1).coerceAtLeast(0)
                    Key.MoveHome -> 0
                    Key.MoveEnd -> optionCount - 1
                    else -> focusedIndex
                }
                if (target != focusedIndex) onMoveFocus(target)
            }
            true
        }

        isChoose -> {
            if (isDown && focused != null) {
                spent.spend(event.key)
                onChoose(focused)
            }
            true
        }

        isBack -> {
            if (isDown) {
                spent.spend(event.key)
                onClose()
            }
            true
        }

        else -> false
    }
}

private class PickerMenuPositionProvider(
    private val controlsTop: Int?,
    private val pickerTop: Int?,
    private val horizontalMargin: Int,
    private val verticalMargin: Int,
) : DropdownMenuPopupPositionProvider {
    override val transformOrigin: TransformOrigin
        get() = TransformOrigin(pivotFractionX = HALF, pivotFractionY = 1f)

    override fun calculatePosition(
        anchorBounds: IntRect,
        windowSize: IntSize,
        layoutDirection: LayoutDirection,
        popupContentSize: IntSize,
    ): IntOffset {
        val rawX = when (layoutDirection) {
            LayoutDirection.Ltr -> anchorBounds.left
            LayoutDirection.Rtl -> anchorBounds.right - popupContentSize.width
        }
        val maxX = windowSize.width - horizontalMargin - popupContentSize.width
        val x = rawX.coerceIn(horizontalMargin, maxX.coerceAtLeast(horizontalMargin))
        val bottom = if (controlsTop != null && pickerTop != null) {
            anchorBounds.top + (controlsTop - pickerTop)
        } else {
            anchorBounds.top
        }
        val y = (bottom - popupContentSize.height).coerceAtLeast(verticalMargin)
        return IntOffset(x, y)
    }
}

@Composable
private fun PickerOptionRow(
    option: ComparePickerOption,
    isChosen: Boolean,
    onChoose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val nameColor = if (isChosen) colors.primary else colors.onSurface
    val captionColor = if (isChosen) colors.primary else colors.onSurfaceVariant
    val weight = if (isChosen) FontWeight.Bold else FontWeight.Normal
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        modifier = modifier
            .focusRing(colors.secondary, corner = MENU_CORNER)
            .clip(RoundedCornerShape(MENU_CORNER))
            .heightIn(min = 48.dp)
            .selectable(
                selected = isChosen,
                role = Role.RadioButton,
                onClick = onChoose,
            )
            .padding(horizontal = 12.dp, vertical = 6.dp),
    ) {
        Box(Modifier.size(24.dp), contentAlignment = Alignment.Center) {
            if (isChosen) CheckMark(colors.primary, size = 24.dp)
        }
        Column(Modifier.weight(1f)) {
            Text(
                text = option.name,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = weight,
                color = nameColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (option.caption.isNotEmpty()) {
                Text(
                    text = option.caption,
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = weight,
                    color = captionColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
