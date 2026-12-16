package net.sigmabeta.sage.common.routeurl

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class RouteArgTest {
    @Test
    fun `positive long accepts positive decimal values and renders them canonically`() {
        assertEquals(1L, PositiveLongArg.decode("1"))
        assertEquals(42L, PositiveLongArg.decode("42"))
        assertEquals(Long.MAX_VALUE, PositiveLongArg.decode(Long.MAX_VALUE.toString()))
        assertEquals(7L, PositiveLongArg.decode("007"))
        assertEquals("42", PositiveLongArg.encode(42L))
        assertEquals(Long.MAX_VALUE.toString(), PositiveLongArg.encode(Long.MAX_VALUE))
    }

    @Test
    fun `positive long rejects zero negative signs non-digits and overflow`() {
        assertEquals(null, PositiveLongArg.decode("0"))
        assertEquals(null, PositiveLongArg.decode("-3"))
        assertEquals(null, PositiveLongArg.decode("+3"))
        assertEquals(null, PositiveLongArg.decode(""))
        assertEquals(null, PositiveLongArg.decode(" 3"))
        assertEquals(null, PositiveLongArg.decode("3.0"))
        assertEquals(null, PositiveLongArg.decode("abc"))
        assertEquals(null, PositiveLongArg.decode("999999999999999999999999"))
        assertEquals(null, PositiveLongArg.encode(0L))
        assertEquals(null, PositiveLongArg.encode(-1L))
        assertEquals(null, PositiveLongArg.encode(Long.MIN_VALUE))
    }

    @Test
    fun `non-negative int accepts zero through max int`() {
        assertEquals(0, NonNegativeIntArg.decode("0"))
        assertEquals(0, NonNegativeIntArg.decode("000"))
        assertEquals(Int.MAX_VALUE, NonNegativeIntArg.decode(Int.MAX_VALUE.toString()))
        assertEquals("0", NonNegativeIntArg.encode(0))
        assertEquals(Int.MAX_VALUE.toString(), NonNegativeIntArg.encode(Int.MAX_VALUE))
    }

    @Test
    fun `non-negative int rejects negatives signs non-digits and overflow`() {
        assertEquals(null, NonNegativeIntArg.decode("-1"))
        assertEquals(null, NonNegativeIntArg.decode("+1"))
        assertEquals(null, NonNegativeIntArg.decode(""))
        assertEquals(null, NonNegativeIntArg.decode("1a"))
        assertEquals(null, NonNegativeIntArg.decode("2147483648"))
        assertEquals(null, NonNegativeIntArg.decode("999999999999999999999"))
        assertEquals(null, NonNegativeIntArg.encode(-1))
        assertEquals(null, NonNegativeIntArg.encode(Int.MIN_VALUE))
    }

    @Test
    fun `restricted string uses only its allowed charset and never percent encodes`() {
        val arg = RestrictedStringArg.of("abcXYZ0123_.:-")
        assertEquals("a_b:2-3", arg.encode("a_b:2-3"))
        assertEquals("a_b:2-3", arg.decode("a_b:2-3"))
        assertEquals(null, arg.encode(""))
        assertEquals(null, arg.decode(""))
        assertEquals(null, arg.encode("a/b"))
        assertEquals(null, arg.decode("a/b"))
        assertEquals(null, arg.encode("a%20b"))
        assertEquals(null, arg.decode("a%20b"))
        assertEquals(null, arg.encode("a b"))
    }

    @Test
    fun `restricted string accepts a collection of characters`() {
        val arg = RestrictedStringArg(('a'..'c') + ('0'..'1'))
        assertEquals("ab10", arg.decode("ab10"))
        assertEquals(null, arg.decode("d"))
    }

    @Test
    fun `percent encoding leaves the unreserved set and encodes everything else`() {
        assertEquals("AZaz09-._~", percentEncode("AZaz09-._~"))
        assertEquals("a%20b", percentEncode("a b"))
        assertEquals("a%2Fb", percentEncode("a/b"))
        assertEquals("a%3Fb%23c%26d%3De%2Bf%25g", percentEncode("a?b#c&d=e+f%g"))
        assertEquals("%E2%9C%93", percentEncode("✓"))
        assertEquals("%F0%9F%98%80", percentEncode("\uD83D\uDE00"))
        assertEquals("", percentEncode(""))
    }

    @Test
    fun `percent decoding decodes escapes utf8 pairs and optionally plus`() {
        assertEquals("a b", percentDecode("a%20b"))
        assertEquals("a/b", percentDecode("a%2Fb"))
        assertEquals("a%2Fb", percentDecode("a%252Fb"))
        assertEquals("✓", percentDecode("%E2%9C%93"))
        assertEquals("\uD83D\uDE00", percentDecode("%F0%9F%98%80"))
        assertEquals("a+b", percentDecode("a+b"))
        assertEquals("a b", percentDecode("a+b", plusAsSpace = true))
        assertEquals("a b c", percentDecode("a+b%20c", plusAsSpace = true))
        assertEquals("ok", percentDecode("ok"))
    }

    @Test
    fun `percent decoding rejects malformed escapes and invalid utf8`() {
        assertEquals(null, percentDecode("%"))
        assertEquals(null, percentDecode("%2"))
        assertEquals(null, percentDecode("%ZZ"))
        assertEquals(null, percentDecode("a%2G"))
        assertEquals(null, percentDecode("%C3%28"))
        assertEquals(null, percentDecode("%FF"))
    }

    @Test
    fun `percent encoded string argument uses the percent codec`() {
        val pathArg = PercentEncodedStringArg()
        assertEquals("a%20b", pathArg.encode("a b"))
        assertEquals("a b", pathArg.decode("a%20b"))
        assertEquals("a+b", pathArg.decode("a+b"))
        assertEquals(null, pathArg.decode("%ZZ"))

        val queryArg = PercentEncodedStringArg(plusAsSpace = true)
        assertEquals("a b", queryArg.decode("a+b"))
        assertEquals("a%20b", queryArg.encode("a b"))
        assertEquals("", queryArg.encode(""))
        assertEquals("", queryArg.decode(""))
    }

    @Test
    fun `raw string passes segments through without decoding`() {
        assertEquals("hello", RawStringArg.decode("hello"))
        assertEquals("hello%20world", RawStringArg.decode("hello%20world"))
        assertEquals("hello%20world", RawStringArg.encode("hello%20world"))
        assertEquals(null, RawStringArg.decode(""))
        assertEquals(null, RawStringArg.encode(""))
        assertEquals(null, RawStringArg.encode("a/b"))
        assertEquals(null, RawStringArg.encode("a?b"))
        assertEquals(null, RawStringArg.encode("a#b"))
        assertEquals(null, RawStringArg.encode("a b"))
    }
}
