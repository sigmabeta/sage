package net.sigmabeta.sage.ui

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Android
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.material.icons.filled.CenterFocusStrong
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.CheckCircleOutline
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.Computer
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.RepeatOne
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Smartphone
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.filled.ZoomIn
import androidx.compose.ui.graphics.vector.ImageVector
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class IconVectorTest {
    @Test
    fun everyLibraryIconMatchesTheLibraryVector() {
        val icons = allIcons()
        val exempt = icons.filter { it.expectedLibraryVector() == null }
        assertEquals(customIcons, exempt.toSet(), "only the known custom icons may skip the library comparison")
        exempt.forEach { icon ->
            val name = icon.vector().name
            assertFalse(
                name.startsWith("Filled.") || name.startsWith("AutoMirrored."),
                "$icon is exempt from comparison but has a Material vector name: $name",
            )
        }
        icons.forEach { icon ->
            val expected = icon.expectedLibraryVector() ?: return@forEach
            assertEquals(expected, icon.vector(), "$icon differs from the Material icon vector")
        }
    }

    @Test
    fun everyIconResolvesToANamedVector() {
        val icons = allIcons()
        assertEquals(icons.size, icons.distinct().size)
        icons.forEach { icon ->
            val vector = icon.vector()
            assertTrue(vector.name.isNotBlank(), "$icon has no vector name")
            assertTrue(vector.root.size > 0, "$icon has no vector paths")
        }
    }

    private fun allIcons(): List<Icon> = Icon::class.sealedSubclasses.map { subclass ->
        requireNotNull(subclass.objectInstance) { "${subclass.qualifiedName} is not an object" }
    }

    private val customIcons: Set<Icon> = setOf(
        Icon.Album,
        Icon.CrossOut,
        Icon.CrossOutError,
        Icon.CrossOutMenu,
        Icon.Description,
        Icon.Difficulty,
        Icon.FavoriteEmpty,
        Icon.FavoriteFilled,
        Icon.Minus,
        Icon.OfflineFilled,
        Icon.OfflineOutline,
        Icon.SearchYoutube,
        Icon.Tag,
    )

    private fun Icon.expectedLibraryVector(): ImageVector? = when (this) {
        is Icon.Album -> null
        is Icon.Android -> Icons.Default.Android
        is Icon.Back -> Icons.AutoMirrored.Default.ArrowBack
        is Icon.Bedtime -> Icons.Default.Bedtime
        is Icon.Browse -> Icons.AutoMirrored.Default.List
        is Icon.Calendar -> Icons.Default.DateRange
        is Icon.Caret -> Icons.Default.KeyboardArrowDown
        is Icon.Check -> Icons.Default.Check
        is Icon.CheckCircle -> Icons.Default.CheckCircle
        is Icon.CheckCircleOutline -> Icons.Default.CheckCircleOutline
        is Icon.Chip -> Icons.Default.Memory
        is Icon.Clear -> Icons.Default.Clear
        is Icon.CloudOff -> Icons.Default.CloudOff
        is Icon.Computer -> Icons.Default.Computer
        is Icon.Delete -> Icons.Default.Delete
        is Icon.CrossOut -> null
        is Icon.CrossOutError -> null
        is Icon.CrossOutMenu -> null
        is Icon.Description -> null
        is Icon.Difficulty -> null
        is Icon.Edit -> Icons.Default.Edit
        is Icon.Error -> Icons.Default.Error
        is Icon.FavoriteEmpty -> null
        is Icon.FavoriteFilled -> null
        is Icon.Forward -> Icons.AutoMirrored.Default.ArrowForward
        is Icon.Highlight -> Icons.Default.CenterFocusStrong
        is Icon.Home -> Icons.Default.Home
        is Icon.Library -> Icons.Default.LibraryMusic
        is Icon.Lock -> Icons.Default.Lock
        is Icon.Menu -> Icons.Default.Menu
        is Icon.Minus -> null
        is Icon.MusicNote -> Icons.Default.MusicNote
        is Icon.OfflineFilled -> null
        is Icon.OfflineOutline -> null
        is Icon.Overflow -> Icons.Default.MoreVert
        is Icon.Pause -> Icons.Default.Pause
        is Icon.Person -> Icons.Default.Person
        is Icon.Play -> Icons.Default.PlayArrow
        is Icon.Plus -> Icons.Default.Add
        is Icon.QueueMusic -> Icons.AutoMirrored.Default.QueueMusic
        is Icon.Refresh -> Icons.Default.Refresh
        is Icon.Repeat -> Icons.Default.Repeat
        is Icon.RepeatOne -> Icons.Default.RepeatOne
        is Icon.Save -> Icons.Default.Save
        is Icon.Search -> Icons.Default.Search
        is Icon.SearchYoutube -> null
        is Icon.Settings -> Icons.Default.Settings
        is Icon.Shuffle -> Icons.Default.Shuffle
        is Icon.SkipNext -> Icons.Default.SkipNext
        is Icon.SkipPrevious -> Icons.Default.SkipPrevious
        is Icon.Smartphone -> Icons.Default.Smartphone
        is Icon.Tag -> null
        is Icon.Visibility -> Icons.Default.Visibility
        is Icon.VisibilityOff -> Icons.Default.VisibilityOff
        is Icon.Warning -> Icons.Default.Warning
        is Icon.ZoomIn -> Icons.Default.ZoomIn
    }
}
