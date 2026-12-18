package net.sigmabeta.sage.ui

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Android
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Smartphone
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class IconVectorTest {
    @Test
    fun androidUsesMaterialGlyph() {
        assertEquals(Icons.Default.Android, Icon.Android.vector())
    }

    @Test
    fun settingsUsesMaterialGear() {
        assertEquals(Icons.Default.Settings, Icon.Settings.vector())
    }

    @Test
    fun smartphoneUsesMaterialGlyph() {
        assertEquals(Icons.Default.Smartphone, Icon.Smartphone.vector())
    }

    @Test
    fun everyIconResolvesToANamedVector() {
        assertEquals(icons.size, icons.distinct().size)
        icons.forEach { icon ->
            val vector = icon.vector()
            assertTrue(vector.name.isNotBlank(), "$icon has no vector name")
            assertTrue(vector.root.size > 0, "$icon has no vector paths")
        }
    }

    private companion object {
        val icons: List<Icon> = listOf(
            Icon.Album,
            Icon.Android,
            Icon.Back,
            Icon.Bedtime,
            Icon.Browse,
            Icon.Calendar,
            Icon.Caret,
            Icon.CheckCircle,
            Icon.CheckCircleOutline,
            Icon.Chip,
            Icon.Clear,
            Icon.CloudOff,
            Icon.Computer,
            Icon.Delete,
            Icon.CrossOut,
            Icon.CrossOutError,
            Icon.CrossOutMenu,
            Icon.Description,
            Icon.Difficulty,
            Icon.Edit,
            Icon.Error,
            Icon.FavoriteEmpty,
            Icon.FavoriteFilled,
            Icon.Forward,
            Icon.Home,
            Icon.Library,
            Icon.Lock,
            Icon.Menu,
            Icon.Minus,
            Icon.MusicNote,
            Icon.OfflineFilled,
            Icon.OfflineOutline,
            Icon.Overflow,
            Icon.Pause,
            Icon.Person,
            Icon.Play,
            Icon.Plus,
            Icon.QueueMusic,
            Icon.Refresh,
            Icon.Repeat,
            Icon.RepeatOne,
            Icon.Save,
            Icon.Search,
            Icon.SearchYoutube,
            Icon.Settings,
            Icon.Shuffle,
            Icon.SkipNext,
            Icon.SkipPrevious,
            Icon.Smartphone,
            Icon.Tag,
            Icon.Visibility,
            Icon.VisibilityOff,
            Icon.Warning,
        )
    }
}
