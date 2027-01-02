package net.sigmabeta.sage.plugins.android

import org.w3c.dom.Document
import org.w3c.dom.Element
import org.xml.sax.InputSource
import java.io.StringReader
import java.io.StringWriter
import java.util.Locale
import javax.xml.XMLConstants
import javax.xml.parsers.DocumentBuilder
import javax.xml.parsers.DocumentBuilderFactory
import javax.xml.transform.TransformerFactory
import javax.xml.transform.dom.DOMSource
import javax.xml.transform.stream.StreamResult
import kotlin.math.cos
import kotlin.math.sin

/** The vector with the stripe ring, which every striped background draws over the app's own. */
const val DEBUG_STRIPES_DRAWABLE = "sage_debug_stripes"

/** An adaptive icon whose background is striped, and that [background], a layer list, each as the text of its file. */
class StripedIcon(val icon: String, val background: String)

/**
 * The stripe ring on an adaptive icon's 108 dp canvas, transparent inside [RING_INNER_RADIUS]. It reaches the edge of
 * the canvas, so a launcher's square mask shows stripes in its corners too. The white wedges lie on solid black and not
 * between black ones, which would let the app's background through along their edges.
 */
fun debugStripesVector(): String {
    val inner = coordinate(RING_INNER_RADIUS)
    val across = coordinate(2 * RING_INNER_RADIUS)
    val black = "M0,0H108V108H0ZM${coordinate(CENTER - RING_INNER_RADIUS)},54" +
        "a$inner,$inner 0 1,0 $across,0a$inner,$inner 0 1,0 -$across,0Z"
    val white = (0 until WHITE_WEDGES).joinToString("\n") { wedge ->
        "    <path android:fillColor=\"#FFFFFFFF\" android:pathData=\"${wedgePath(wedge * 2 * WEDGE_DEGREES)}\" />"
    }
    return """
        |<?xml version="1.0" encoding="utf-8"?>
        |<vector xmlns:android="$ANDROID_NAMESPACE"
        |    android:width="108dp"
        |    android:height="108dp"
        |    android:viewportWidth="108"
        |    android:viewportHeight="108">
        |    <path android:fillColor="#FF111111" android:fillType="evenOdd" android:pathData="$black" />
        |$white
        |</vector>
        |
    """.trimMargin()
}

/**
 * The adaptive icon [xml] with its background, whether a reference or drawn inside the file, moved into a layer list
 * under the stripes. The icon names that list as `@drawable/`[backgroundName]. Every other layer stays as it is. Null
 * when [xml] is no adaptive icon or has no background.
 */
fun stripeAdaptiveIcon(xml: String, backgroundName: String): StripedIcon? {
    val icon = documentBuilder().parse(InputSource(StringReader(xml)))
    val adaptiveIcon = icon.documentElement.takeIf { it.tagName == "adaptive-icon" }
    val original = adaptiveIcon?.childElement("background") ?: return null

    val background = documentBuilder().newDocument()
    val layers = background.createElement("layer-list")
    background.appendChild(layers)
    // The moved background may use any prefix the icon's root declares, such as `aapt`.
    val rootAttributes = icon.documentElement.attributes
    (0 until rootAttributes.length).map(rootAttributes::item)
        .filter { it.namespaceURI == XMLConstants.XMLNS_ATTRIBUTE_NS_URI }
        .forEach { layers.setAttributeNS(it.namespaceURI, it.nodeName, it.nodeValue) }
    layers.appendChild(background.renameNode(background.importNode(original, true), null, "item"))
    layers.appendChild(background.drawableElement("item", DEBUG_STRIPES_DRAWABLE))

    original.parentNode.replaceChild(icon.drawableElement("background", backgroundName), original)
    return StripedIcon(icon.text(), background.text())
}

/** A wedge [WEDGE_DEGREES] wide, clockwise from [startDegrees], from the inner circle to past the canvas's corners. */
private fun wedgePath(startDegrees: Double): String {
    val end = startDegrees + WEDGE_DEGREES
    val inner = coordinate(RING_INNER_RADIUS)
    return "M${point(RING_INNER_RADIUS, startDegrees)}L${point(BEYOND_CORNERS, startDegrees)}" +
        "L${point(BEYOND_CORNERS, end)}L${point(RING_INNER_RADIUS, end)}" +
        "A$inner,$inner 0 0,0 ${point(RING_INNER_RADIUS, startDegrees)}Z"
}

private fun point(radius: Double, degrees: Double): String {
    val angle = Math.toRadians(degrees)
    return coordinate(CENTER + radius * cos(angle)) + "," + coordinate(CENTER + radius * sin(angle))
}

private fun coordinate(value: Double): String = String.format(Locale.ROOT, "%.3f", value)

private fun Element.childElement(name: String): Element? =
    (0 until childNodes.length).map(childNodes::item).filterIsInstance<Element>().firstOrNull { it.tagName == name }

private fun Document.drawableElement(tag: String, drawable: String): Element = createElement(tag).also {
    it.setAttributeNS(ANDROID_NAMESPACE, "android:drawable", "@drawable/$drawable")
}

private fun documentBuilder(): DocumentBuilder =
    DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }.newDocumentBuilder()

private fun Document.text(): String {
    xmlStandalone = true
    val text = StringWriter()
    TransformerFactory.newInstance().newTransformer().transform(DOMSource(this), StreamResult(text))
    return text.toString()
}

private const val ANDROID_NAMESPACE = "http://schemas.android.com/apk/res/android"
private const val CENTER = 54.0

/** A launcher shows the middle 72 dp, so a circular one shows the outer 6.5 dp of its icon striped. */
private const val RING_INNER_RADIUS = 29.5

/** Farther than the canvas's corners, 76.4 from the centre. The canvas clips what lies outside it. */
private const val BEYOND_CORNERS = 80.0
private const val WHITE_WEDGES = 20
private const val WEDGE_DEGREES = 360.0 / (2 * WHITE_WEDGES)
