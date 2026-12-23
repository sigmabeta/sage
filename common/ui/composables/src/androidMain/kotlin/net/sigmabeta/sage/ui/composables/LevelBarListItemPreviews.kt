package net.sigmabeta.sage.ui.composables

import android.content.res.Configuration
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.persistentSetOf
import net.sigmabeta.sage.appcomm.SageAction
import net.sigmabeta.sage.components.Level
import net.sigmabeta.sage.components.LevelBarListModel
import net.sigmabeta.sage.ui.composables.previews.PreviewActionSink
import net.sigmabeta.sage.ui.composables.previews.SagePreview

@Preview
@Composable
private fun Light() {
    SagePreview {
        Column(
            modifier = Modifier.background(MaterialTheme.colorScheme.background),
        ) {
            OneLevel()
            TwoLevels()
            ThreeLevels()
            ExcessPastLevel()
            ExcessPastEnd()
            HiddenLevel()
        }
    }
}

@Preview(uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun Dark() {
    SagePreview {
        Column(
            modifier = Modifier.background(MaterialTheme.colorScheme.background),
        ) {
            OneLevel()
            TwoLevels()
            ThreeLevels()
            ExcessPastLevel()
            ExcessPastEnd()
            HiddenLevel()
        }
    }
}

@Preview
@Composable
private fun RightToLeftLight() {
    SagePreview {
        RightToLeftColumn()
    }
}

@Preview(uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun RightToLeftDark() {
    SagePreview {
        RightToLeftColumn()
    }
}

@Preview
@Composable
private fun NarrowLight() {
    SagePreview {
        NarrowColumn()
    }
}

@Preview(uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun NarrowDark() {
    SagePreview {
        NarrowColumn()
    }
}

@Composable
private fun RightToLeftColumn() {
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
        Column(
            modifier = Modifier.background(MaterialTheme.colorScheme.background),
        ) {
            LevelBar(
                LevelBarListModel(
                    levelBarId = "rtl",
                    title = "זיכרון",
                    levels = persistentListOf(
                        Level(id = "used", label = "בשימוש", value = 25.0, valueText = "25 ג״ב"),
                        Level(id = "reserved", label = "שמור", value = 10.0, valueText = "10 ג״ב"),
                        Level(id = "budget", label = "תקציב", value = 20.0, valueText = "20 ג״ב"),
                    ),
                    start = 0.0,
                    end = 32.0,
                    startLabel = "0 ג״ב",
                    endLabel = "32 ג״ב",
                ),
            )
            LevelBar(
                LevelBarListModel(
                    levelBarId = "rtl-excess",
                    title = "זיכרון",
                    levels = persistentListOf(
                        Level(id = "used", label = "בשימוש", value = 40.0, valueText = "40 ג״ב"),
                        Level(id = "budget", label = "תקציב", value = 20.0, valueText = "20 ג״ב"),
                    ),
                    start = 0.0,
                    end = 32.0,
                    startLabel = "0 ג״ב",
                    endLabel = "32 ג״ב",
                ),
            )
        }
    }
}

@Composable
private fun NarrowColumn() {
    Column(
        modifier = Modifier.background(MaterialTheme.colorScheme.background),
    ) {
        Box(modifier = Modifier.width(320.dp)) {
            LevelBar(
                LevelBarListModel(
                    levelBarId = "narrow",
                    title = "Memory",
                    levels = persistentListOf(
                        Level(id = "used", label = "Used", value = 25.0, valueText = "25 GB"),
                        Level(
                            id = "reserved",
                            label = "Reserved for queued work",
                            value = 10.0,
                            valueText = "10 GB",
                        ),
                        Level(id = "budget", label = "Budget", value = 20.0, valueText = "20 GB"),
                    ),
                    start = 0.0,
                    end = 32.0,
                    startLabel = "0 GB",
                    endLabel = "32 GB",
                ),
            )
        }
    }
}

@Composable
private fun OneLevel() {
    LevelBar(
        LevelBarListModel(
            levelBarId = "one",
            title = "Memory",
            levels = persistentListOf(
                Level(id = "used", label = "Used", value = 18.0, valueText = "18 GB"),
            ),
            start = 0.0,
            end = 32.0,
            startLabel = "0 GB",
            endLabel = "32 GB",
        ),
    )
}

@Composable
private fun TwoLevels() {
    LevelBar(
        LevelBarListModel(
            levelBarId = "two",
            title = "Memory",
            levels = persistentListOf(
                Level(id = "used", label = "Used", value = 12.0, valueText = "12 GB"),
                Level(id = "budget", label = "Budget", value = 24.0, valueText = "24 GB"),
            ),
            start = 0.0,
            end = 32.0,
            startLabel = "0 GB",
            endLabel = "32 GB",
        ),
    )
}

@Composable
private fun ThreeLevels() {
    LevelBar(
        LevelBarListModel(
            levelBarId = "three",
            title = "Memory",
            levels = persistentListOf(
                Level(id = "used", label = "Used", value = 8.0, valueText = "8 GB"),
                Level(id = "reserved", label = "Reserved", value = 14.0, valueText = "14 GB"),
                Level(id = "budget", label = "Budget", value = 24.0, valueText = "24 GB"),
            ),
            start = 0.0,
            end = 32.0,
            startLabel = "0 GB",
            endLabel = "32 GB",
        ),
    )
}

@Composable
private fun ExcessPastLevel() {
    LevelBar(
        LevelBarListModel(
            levelBarId = "excess-past-level",
            title = "Memory",
            levels = persistentListOf(
                Level(id = "used", label = "Used", value = 25.0, valueText = "25 GB"),
                Level(id = "reserved", label = "Reserved", value = 10.0, valueText = "10 GB"),
                Level(id = "budget", label = "Budget", value = 20.0, valueText = "20 GB"),
            ),
            start = 0.0,
            end = 32.0,
            startLabel = "0 GB",
            endLabel = "32 GB",
        ),
    )
}

@Composable
private fun ExcessPastEnd() {
    LevelBar(
        LevelBarListModel(
            levelBarId = "excess-past-end",
            title = "Memory",
            levels = persistentListOf(
                Level(id = "used", label = "Used", value = 40.0, valueText = "40 GB"),
                Level(id = "budget", label = "Budget", value = 20.0, valueText = "20 GB"),
            ),
            start = 0.0,
            end = 32.0,
            startLabel = "0 GB",
            endLabel = "32 GB",
        ),
    )
}

@Composable
private fun HiddenLevel() {
    LevelBar(
        LevelBarListModel(
            levelBarId = "hidden-level",
            title = "Memory",
            levels = persistentListOf(
                Level(id = "used", label = "Used", value = 25.0, valueText = "25 GB"),
                Level(id = "reserved", label = "Reserved", value = 10.0, valueText = "10 GB"),
                Level(id = "budget", label = "Budget", value = 20.0, valueText = "20 GB"),
            ),
            start = 0.0,
            end = 32.0,
            startLabel = "0 GB",
            endLabel = "32 GB",
            hiddenLevelIds = persistentSetOf("reserved"),
            onToggleLevel = { SageAction.Noop },
        ),
    )
}

@Composable
private fun LevelBar(model: LevelBarListModel) {
    LevelBarListItem(
        model = model,
        actionSink = PreviewActionSink { },
        modifier = Modifier,
        padding = PaddingValues(horizontal = 16.dp),
    )
}
