import net.sigmabeta.sage.plugins.android.debugStripesVector
import net.sigmabeta.sage.plugins.android.stripeAdaptiveIcon
import org.w3c.dom.Element
import javax.xml.parsers.DocumentBuilderFactory
import kotlin.math.hypot
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The XML `sage.android.app` generates for a debug build's launcher icon. */
class DebugIconStripesTest {
    private fun root(xml: String): Element =
        DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }
            .newDocumentBuilder().parse(xml.byteInputStream()).documentElement

    private fun Element.elements(): List<Element> =
        (0 until childNodes.length).map(childNodes::item).filterIsInstance<Element>()

    private fun Element.android(name: String): String = getAttributeNS(ANDROID, name)

    /** Each layer's tag and the drawable it names, in order. */
    private fun layers(xml: String): List<Pair<String, String>> =
        root(xml).elements().map { it.tagName to it.android("drawable") }

    private fun adaptiveIcon(layers: String) =
        """
        <?xml version="1.0" encoding="utf-8"?>
        <!-- The app's own comment. -->
        <adaptive-icon xmlns:android="$ANDROID" xmlns:aapt="http://schemas.android.com/aapt">
            $layers
        </adaptive-icon>
        """.trimIndent()

    @Test
    fun `only the background changes, and the new one is the app's own under the stripes`() {
        val striped = assertNotNull(
            stripeAdaptiveIcon(
                adaptiveIcon(
                    """
                    <background android:drawable="@drawable/ic_launcher_background" />
                    <foreground android:drawable="@drawable/ic_launcher_foreground" />
                    <monochrome android:drawable="@drawable/ic_launcher_monochrome" />
                    """,
                ),
                "sage_debug_ic_launcher_round_background",
            ),
        )

        assertEquals("adaptive-icon", root(striped.icon).tagName)
        assertEquals(
            listOf(
                "background" to "@drawable/sage_debug_ic_launcher_round_background",
                "foreground" to "@drawable/ic_launcher_foreground",
                "monochrome" to "@drawable/ic_launcher_monochrome",
            ),
            layers(striped.icon),
        )
        assertEquals("layer-list", root(striped.background).tagName)
        assertEquals(
            listOf("item" to "@drawable/ic_launcher_background", "item" to "@drawable/sage_debug_stripes"),
            layers(striped.background),
        )
    }

    @Test
    fun `a colour background is kept as a colour, and an icon without a monochrome layer gets none`() {
        val striped = assertNotNull(
            stripeAdaptiveIcon(
                adaptiveIcon(
                    """
                    <background android:drawable="@color/ic_launcher_background" />
                    <foreground android:drawable="@drawable/ic_launcher_foreground" />
                    """,
                ),
                "sage_debug_ic_launcher_background",
            ),
        )

        assertEquals(
            listOf(
                "background" to "@drawable/sage_debug_ic_launcher_background",
                "foreground" to "@drawable/ic_launcher_foreground",
            ),
            layers(striped.icon),
        )
        assertEquals(
            listOf("item" to "@color/ic_launcher_background", "item" to "@drawable/sage_debug_stripes"),
            layers(striped.background),
        )
    }

    @Test
    fun `a background drawn inside the icon file moves into the new one whole`() {
        val striped = assertNotNull(
            stripeAdaptiveIcon(
                adaptiveIcon(
                    """<background><inset android:drawable="@color/plain" android:inset="1dp" /></background>""",
                ),
                "sage_debug_ic_launcher_background",
            ),
        )

        assertTrue(root(striped.icon).elements().single().elements().isEmpty(), striped.icon)
        val inset = root(striped.background).elements().first().elements().single()
        assertEquals("inset", inset.tagName)
        assertEquals("@color/plain", inset.android("drawable"))
        assertEquals("1dp", inset.android("inset"))
    }

    @Test
    fun `a file that is no adaptive icon, or has no background, is left alone`() {
        assertNull(stripeAdaptiveIcon("""<bitmap xmlns:android="$ANDROID" android:src="@drawable/x" />""", "any"))
        assertNull(stripeAdaptiveIcon(adaptiveIcon("""<foreground android:drawable="@drawable/x" />"""), "any"))
    }

    @Test
    fun `the ring is twenty white wedges on black, from its inner circle past the corners of the canvas`() {
        val vector = root(debugStripesVector())

        assertEquals(listOf("108", "108"), listOf("viewportWidth", "viewportHeight").map { vector.android(it) })
        val paths = vector.elements()
        assertEquals(listOf("#FF111111") + List(20) { "#FFFFFFFF" }, paths.map { it.android("fillColor") })
        paths.drop(1).forEach { wedge ->
            // The path ends where it starts, so its four corners are five points.
            val radii = Regex("""([\d.-]+),([\d.-]+)(?=[LAZ])""").findAll(wedge.android("pathData"))
                .distinctBy { it.value }
                .map { hypot(it.groupValues[1].toDouble() - 54, it.groupValues[2].toDouble() - 54) }.toList()
            assertEquals(4, radii.size, wedge.android("pathData"))
            assertEquals(listOf(29.5, 29.5), radii.sorted().take(2).map { Math.round(it * 100) / 100.0 })
            assertTrue(radii.sorted().drop(2).all { it > hypot(54.0, 54.0) }, radii.toString())
        }
    }

    private companion object {
        const val ANDROID = "http://schemas.android.com/apk/res/android"
    }
}
