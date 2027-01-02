package net.sigmabeta.sage.ui.imageviewer

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import kotlinx.collections.immutable.ImmutableList
import net.sigmabeta.sage.appcomm.ActionSink
import net.sigmabeta.sage.components.ImageCardLabel
import net.sigmabeta.sage.ui.Icon as SageIcon
import net.sigmabeta.sage.ui.composables.LabelRow
import net.sigmabeta.sage.ui.vector

/** The test tag of the controls below or beside the images. */
const val IMAGE_COMPARE_CONTROLS_TAG = "sage.imageCompare.controls"

/** The controls, which never lie over the images. They take at least the room [arrangement] gives them. */
@Composable
internal fun CompareControls(
    state: ImageCompareState,
    text: ImageCompareText,
    labels: ImmutableList<ImageCardLabel>,
    pickers: ImmutableList<ComparePicker>,
    actionSink: ActionSink,
    arrangement: CompareArrangement,
    imageFocus: FocusRequester,
    menuState: CompareMenuState,
    modifier: Modifier,
) {
    val sheet = remember { PickerSheetState() }
    for (picker in pickers) sheet.ensureFocus(picker.id)
    val close = {
        sheet.close()
        menuState.isOpen = false
    }
    val open = { id: String, byKeyboard: Boolean ->
        sheet.open(id, byKeyboard)
        menuState.isOpen = true
    }
    val choose = { picker: ComparePicker, option: ComparePickerOption ->
        val wasChosen = option.id == picker.selectedId
        close()
        if (!wasChosen) actionSink.sendAction(ImageCompareAction.PickerSelected(picker.id, option.id))
    }
    menuState.isOpen = sheet.openId != null
    menuState.dismiss = close
    HoldMenuEscape(isOpen = sheet.openId != null, onEscape = close)
    val windowSize = LocalWindowInfo.current.containerSize
    LaunchedEffect(arrangement, windowSize) { if (sheet.openId != null) close() }
    val pickerEnabled = state.currentItem != null
    LaunchedEffect(pickers, pickerEnabled) {
        val openId = sheet.openId ?: return@LaunchedEffect
        val picker = pickers.firstOrNull { it.id == openId }
        if (!pickerEnabled || picker == null || picker.options.isEmpty()) close()
    }
    LaunchedEffect(sheet.openId, sheet.pendingFocus) { sheet.restoreFocus(imageFocus) }
    ControlsPanel(
        state = state,
        text = text,
        labels = labels,
        pickers = pickers,
        arrangement = arrangement,
        openPickerId = sheet.openId,
        controlsTop = sheet.controlsTop,
        focusRequesters = sheet.focus,
        repeats = menuState.repeats,
        onTop = { sheet.controlsTop = it },
        onOpen = open,
        onClose = close,
        onChoose = choose,
        modifier = modifier,
    )
}

private sealed interface CompareFocusTarget {
    data object Image : CompareFocusTarget
    data class Picker(val id: String) : CompareFocusTarget
}

private class PickerSheetState {
    var openId by mutableStateOf<String?>(null)
    var openedByKeyboard by mutableStateOf(false)
    var pendingFocus by mutableStateOf<CompareFocusTarget?>(null)
    var controlsTop by mutableStateOf<Int?>(null)
    val focus = mutableMapOf<String, FocusRequester>()

    fun ensureFocus(id: String) {
        if (id !in focus) focus[id] = FocusRequester()
    }

    fun open(id: String, byKeyboard: Boolean) {
        openId = id
        openedByKeyboard = byKeyboard
    }

    fun close() {
        val id = openId ?: return
        openId = null
        pendingFocus = if (openedByKeyboard) CompareFocusTarget.Picker(id) else CompareFocusTarget.Image
    }

    suspend fun restoreFocus(imageFocus: FocusRequester) {
        val target = pendingFocus
        if (openId != null || target == null) return
        withFrameNanos { }
        when (target) {
            CompareFocusTarget.Image -> imageFocus.requestFocus()
            is CompareFocusTarget.Picker -> (focus[target.id] ?: imageFocus).requestFocus()
        }
        pendingFocus = null
    }
}

@Composable
private fun ControlsPanel(
    state: ImageCompareState,
    text: ImageCompareText,
    labels: ImmutableList<ImageCardLabel>,
    pickers: ImmutableList<ComparePicker>,
    arrangement: CompareArrangement,
    openPickerId: String?,
    controlsTop: Int?,
    focusRequesters: Map<String, FocusRequester>,
    repeats: KeyRepeats,
    onTop: (Int) -> Unit,
    onOpen: (String, Boolean) -> Unit,
    onClose: () -> Unit,
    onChoose: (ComparePicker, ComparePickerOption) -> Unit,
    modifier: Modifier,
) {
    val isAtSide = arrangement == CompareArrangement.SIDE
    val sides = if (isAtSide) WindowInsetsSides.End else WindowInsetsSides.Horizontal
    val room = if (isAtSide) {
        Modifier.width(arrangement.controls).fillMaxHeight()
    } else {
        Modifier.fillMaxWidth().heightIn(min = arrangement.controls)
    }
    val pickerEnabled = state.currentItem != null
    val pickerArgs = PickerArgs(
        pickers = pickers,
        openId = openPickerId,
        enabled = pickerEnabled,
        controlsTop = if (arrangement == CompareArrangement.SIDE) null else controlsTop,
        focusRequesters = focusRequesters,
        repeats = repeats,
        onOpen = onOpen,
        onClose = onClose,
        onChoose = onChoose,
    )
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainer,
        shadowElevation = CONTROLS_ELEVATION,
        modifier = modifier
            .testTag(IMAGE_COMPARE_CONTROLS_TAG)
            .onGloballyPositioned { onTop(it.boundsInWindow().top.toInt()) },
    ) {
        BoxWithConstraints(
            Modifier
                .windowInsetsPadding(WindowInsets.safeDrawing.only(sides + WindowInsetsSides.Bottom))
                .then(room),
        ) {
            ControlsBoard(state, text, labels, arrangement, isAtSide, pickerArgs)
        }
    }
}

@Composable
private fun ControlsBoard(
    state: ImageCompareState,
    text: ImageCompareText,
    labels: ImmutableList<ImageCardLabel>,
    arrangement: CompareArrangement,
    isAtSide: Boolean,
    pickerArgs: PickerArgs,
) {
    Box(
        modifier = Modifier.fillMaxWidth().then(if (isAtSide) Modifier.fillMaxHeight() else Modifier),
        contentAlignment = if (isAtSide) Alignment.BottomStart else Alignment.TopStart,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .then(if (isAtSide) Modifier.padding(bottom = 8.dp) else Modifier)
                .verticalScroll(rememberScrollState()),
        ) {
            LabelRow(labels, Modifier.padding(horizontal = 12.dp, vertical = 4.dp))
            if (arrangement == CompareArrangement.WIDE) {
                WideControlLine(state, text, pickerArgs)
            } else {
                PickerActionsLine(state, text, pickerArgs)
                MoveLine(state, text)
            }
        }
    }
}

@Immutable
private class PickerArgs(
    val pickers: ImmutableList<ComparePicker>,
    val openId: String?,
    val enabled: Boolean,
    val controlsTop: Int?,
    val focusRequesters: Map<String, FocusRequester>,
    val repeats: KeyRepeats,
    val onOpen: (String, Boolean) -> Unit,
    val onClose: () -> Unit,
    val onChoose: (ComparePicker, ComparePickerOption) -> Unit,
)

@Composable
private fun PickerActionsLine(state: ImageCompareState, text: ImageCompareText, pickerArgs: PickerArgs) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(horizontal = 4.dp),
    ) {
        PickerRow(
            pickers = pickerArgs.pickers,
            openId = pickerArgs.openId,
            enabled = pickerArgs.enabled,
            controlsTop = pickerArgs.controlsTop,
            focusRequesters = pickerArgs.focusRequesters,
            repeats = pickerArgs.repeats,
            onOpen = pickerArgs.onOpen,
            onClose = pickerArgs.onClose,
            onChoose = pickerArgs.onChoose,
            modifier = Modifier.weight(1f),
        )
        ChangeToggles(state, text)
    }
}

@Composable
private fun ChangeToggles(state: ImageCompareState, text: ImageCompareText) {
    ChangeToggle(text.highlight, Key.H, SageIcon.Highlight, state.isHighlightOn, state.canShowChanges) {
        state.toggleHighlight()
    }
    ChangeToggle(text.zoomToChange, Key.Z, SageIcon.ZoomIn, state.isZoomed, state.canShowChanges) {
        state.zoomToChange()
    }
}

@Composable
private fun ChangeToggle(
    name: String,
    key: Key,
    icon: SageIcon,
    isOn: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val tint = when {
        !enabled -> colors.onSurfaceVariant.copy(alpha = DISABLED_ALPHA)
        isOn -> colors.onSecondaryContainer
        else -> colors.onSurfaceVariant
    }
    CompareTooltip(controlTooltip(name, keyName(key))) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .roundFocusRing()
                .size(48.dp)
                .clip(CircleShape)
                .toggleable(
                    value = isOn,
                    enabled = enabled,
                    role = Role.Checkbox,
                    onValueChange = { onClick() },
                ),
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(40.dp)
                    .background(if (isOn) colors.secondaryContainer else Color.Transparent, CircleShape),
            ) {
                Icon(icon.vector(), contentDescription = name, tint = tint)
            }
        }
    }
}

/** The ring of a 48 dp button, just inside its 40 dp circle. */
@Composable
private fun Modifier.roundFocusRing(): Modifier =
    focusRing(MaterialTheme.colorScheme.secondary, corner = 16.dp, insetX = 8.dp, insetY = 8.dp)

@Composable
private fun MoveLine(state: ImageCompareState, text: ImageCompareText, modifier: Modifier = Modifier) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        modifier = modifier.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = 4.dp),
    ) {
        MovementButtons(state, text)
    }
}

@Composable
private fun RowScope.MovementButtons(state: ImageCompareState, text: ImageCompareText) {
    NavButton(true, text, state.canGoBack, state::goBack)
    CompareFlipControl(state, text, Modifier.weight(1f))
    NavButton(false, text, state.canGoForward, state::goForward)
}

@Composable
private fun NavButton(isPrevious: Boolean, text: ImageCompareText, enabled: Boolean, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val name = if (isPrevious) text.previous else text.next
    val icon = if (isPrevious) SageIcon.SkipPrevious else SageIcon.SkipNext
    val buttonColors = IconButtonDefaults.iconButtonColors(
        contentColor = colors.onSurface,
        disabledContentColor = colors.onSurface.copy(alpha = DISABLED_ALPHA),
    )
    CompareTooltip(controlTooltip(name, null)) {
        IconButton(
            onClick = onClick,
            enabled = enabled,
            colors = buttonColors,
            modifier = Modifier.roundFocusRing().size(48.dp),
        ) {
            Icon(icon.vector(), contentDescription = name)
        }
    }
}

@Composable
private fun WideControlLine(state: ImageCompareState, text: ImageCompareText, pickerArgs: PickerArgs) {
    val natural = pickerNaturalWidths(pickerArgs.pickers)
    Layout(
        content = {
            Box(Modifier.padding(horizontal = WIDE_SIDE_PADDING)) {
                PickerRow(
                    pickers = pickerArgs.pickers,
                    openId = pickerArgs.openId,
                    enabled = pickerArgs.enabled,
                    controlsTop = pickerArgs.controlsTop,
                    focusRequesters = pickerArgs.focusRequesters,
                    repeats = pickerArgs.repeats,
                    onOpen = pickerArgs.onOpen,
                    onClose = pickerArgs.onClose,
                    onChoose = pickerArgs.onChoose,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            Box(Modifier.padding(horizontal = WIDE_SIDE_PADDING)) { Row { ChangeToggles(state, text) } }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier.heightIn(min = 56.dp).padding(horizontal = WIDE_SIDE_PADDING),
            ) {
                MovementButtons(state, text)
            }
        },
        modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
    ) { measurables, constraints ->
        val width = constraints.maxWidth
        val pickerNeed = if (natural.isEmpty()) {
            0
        } else {
            pickerRowWidthPx(natural, this) + 2 * WIDE_SIDE_PADDING.roundToPx()
        }
        val maxMove = WIDE_MOVE_WIDTH.roundToPx().coerceAtMost(width)
        val minMove = WIDE_MOVE_MIN.roundToPx().coerceAtMost(width)
        val moveWidth = (width - 2 * pickerNeed).coerceAtMost(maxMove).coerceAtLeast(minMove)
        val sideWidth = ((width - moveWidth) / 2).coerceAtLeast(0)
        val pickers = measurables[0].measure(Constraints(minWidth = sideWidth, maxWidth = sideWidth))
        val actions = measurables[1].measure(Constraints())
        val move = measurables[2].measure(Constraints(minWidth = moveWidth, maxWidth = moveWidth))
        val height = maxOf(constraints.minHeight, pickers.height, actions.height, move.height)
        layout(width, height) {
            val pickersY = (height - pickers.height) / 2
            val actionsY = (height - actions.height) / 2
            val moveY = (height - move.height) / 2
            pickers.placeRelative(0, pickersY)
            actions.placeRelative(width - actions.width, actionsY)
            move.placeRelative((width - move.width) / 2, moveY)
        }
    }
}

private val CONTROLS_ELEVATION = 4.dp
private val WIDE_SIDE_PADDING = 4.dp
private val WIDE_MOVE_WIDTH = 420.dp
private val WIDE_MOVE_MIN = 320.dp
private const val DISABLED_ALPHA = 0.38f
