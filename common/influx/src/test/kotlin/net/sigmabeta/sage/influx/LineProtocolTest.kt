// Wire and file text reads closer to the real bytes with its escapes visible.
@file:Suppress("StringShouldBeRawString")

package net.sigmabeta.sage.influx

import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class LineProtocolTest {
    private val time = Instant.ofEpochSecond(1_700_000_000, 123_456_789)

    @Test
    fun `sorted order encodes tags and fields by key`() {
        val point = Point(
            measurement = "app_runs",
            tags = linkedMapOf("zone" to "b", "host" to "a", "empty" to ""),
            fields = linkedMapOf(
                "ok" to FieldValue.BooleanValue(true),
                "count" to FieldValue.IntegerValue(3),
                "ratio" to FieldValue.FloatValue(0.5),
            ),
            time = time,
        )

        assertEquals(
            "app_runs,host=a,zone=b count=3i,ok=true,ratio=0.5 1700000000123456789",
            LineProtocol.encode(point),
        )
    }

    @Test
    fun `as-given order keeps the maps' order`() {
        val point = Point(
            measurement = "m",
            tags = linkedMapOf("zone" to "b", "host" to "a"),
            fields = linkedMapOf("z" to FieldValue.IntegerValue(1), "a" to FieldValue.StringValue("x")),
            time = time,
        )

        assertEquals("m,zone=b,host=a z=1i,a=\"x\" 1700000000123456789", LineProtocol.encode(point, KeyOrder.AsGiven))
    }

    @Test
    fun `lines and body keep point order`() {
        val one = Point("m", emptyMap(), mapOf("v" to FieldValue.IntegerValue(1)), Instant.ofEpochSecond(1))
        val two = Point("m", emptyMap(), mapOf("v" to FieldValue.IntegerValue(2)), Instant.ofEpochSecond(2))

        assertEquals(listOf("m v=1i 1000000000", "m v=2i 2000000000"), LineProtocol.lines(listOf(one, two)))
        assertEquals("m v=1i 1000000000\nm v=2i 2000000000", LineProtocol.body(listOf(one, two)))
    }

    @Test
    fun `escaping follows the line protocol rules`() {
        assertEquals("a\\,b\\ c=d\\\\e", LineProtocol.escapeMeasurement("a,b c=d\\e"))
        assertEquals("a\\,b\\ c\\=d\\\\e", LineProtocol.escapeKey("a,b c=d\\e"))
        assertEquals("a b c", LineProtocol.escapeKey("a\nb\rc"))
        assertEquals("a b", LineProtocol.escapeMeasurement("a\nb"))
        assertEquals("\"say \\\"hi\\\" \\\\ bye\"", LineProtocol.quoteString("say \"hi\" \\ bye"))
    }

    @Test
    fun `escaped keys and values in a whole line`() {
        val point = Point(
            measurement = "my measure",
            tags = mapOf("dev ice" to "a,b=c"),
            fields = mapOf("f=x" to FieldValue.FloatValue(-2.0)),
            time = Instant.EPOCH,
        )

        assertEquals("my\\ measure,dev\\ ice=a\\,b\\=c f\\=x=-2.0 0", LineProtocol.encode(point))
    }

    @Test
    fun `formatFloat matches Python repr`() {
        val cases = mapOf(
            0.0 to "0.0",
            -0.0 to "-0.0",
            1.0 to "1.0",
            12.0 to "12.0",
            0.1 to "0.1",
            0.5 to "0.5",
            1.5 to "1.5",
            -3.25 to "-3.25",
            123456.789 to "123456.789",
            0.0001 to "0.0001",
            0.00001 to "1e-05",
            0.000012345 to "1.2345e-05",
            1e15 to "1000000000000000.0",
            1234567890123456.0 to "1234567890123456.0",
            1e16 to "1e+16",
            1.5e16 to "1.5e+16",
            1e100 to "1e+100",
            1e-100 to "1e-100",
            0.1 + 0.2 to "0.30000000000000004",
            Double.MAX_VALUE to "1.7976931348623157e+308",
            Double.NaN to "nan",
            Double.POSITIVE_INFINITY to "inf",
            Double.NEGATIVE_INFINITY to "-inf",
        )
        cases.forEach { (value, text) -> assertEquals(text, LineProtocol.formatFloat(value), "$value") }
    }

    @Test
    fun `every field kind formats`() {
        assertEquals("-7i", LineProtocol.formatValue(FieldValue.IntegerValue(-7)))
        assertEquals("1e+16", LineProtocol.formatValue(FieldValue.FloatValue(1e16)))
        assertEquals("false", LineProtocol.formatValue(FieldValue.BooleanValue(false)))
        assertEquals("\"x\"", LineProtocol.formatValue(FieldValue.StringValue("x")))
    }

    @Test
    fun `a point needs a measurement, a field and finite floats`() {
        val field = mapOf("v" to FieldValue.IntegerValue(1))
        assertFailsWith<IllegalArgumentException> { Point(" ", emptyMap(), field, time) }
        assertFailsWith<IllegalArgumentException> { Point("m", emptyMap(), emptyMap(), time) }
        assertFailsWith<IllegalArgumentException> { FieldValue.FloatValue(Double.NaN) }
    }

    @Test
    fun `nanosecond timestamps round trip`() {
        val nanos = 1_700_000_000_123_456_789L
        val point = Point("m", emptyMap(), mapOf("v" to FieldValue.IntegerValue(1)), Point.instantOfNanos(nanos))

        assertEquals(nanos, point.epochNanos)
    }

    @Test
    fun `destination endpoints encode their query values`() {
        val destination = InfluxDestination("http://db:8086/", "my org", "a&b")

        assertEquals("http://db:8086/api/v2/write?org=my+org&bucket=a%26b&precision=ns", destination.writeEndpoint())
        assertEquals("http://db:8086/api/v2/write?org=my+org&bucket=a%26b&precision=s", destination.writeEndpoint("s"))
        assertEquals("http://db:8086/api/v2/query?org=my+org", destination.queryEndpoint())
        assertEquals("http://db:8086/api/v2/delete?org=my+org&bucket=a%26b", destination.deleteEndpoint())
    }
}
