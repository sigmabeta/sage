package net.sigmabeta.sage.cli

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CommandLineTest {
    private val flags = listOf(
        FlagSpec.value("config", "c"),
        FlagSpec.value("socket"),
        FlagSpec.switch("json"),
        FlagSpec.switch("all"),
        FlagSpec.repeatable("output"),
    )
    private val syntax = CliSyntax(flags, removed = mapOf("log-dir" to "settings live in the config file"))
    private val oneDash = CliSyntax(flags, singleDash = true)

    private fun parse(vararg args: String, with: CliSyntax = syntax) = with.parse(args.toList())

    private fun problem(vararg args: String, with: CliSyntax = syntax): UsageProblem =
        assertFailsWith<UsageException> { parse(*args, with = with) }.problem

    @Test
    fun `flags take values separately or inline, before and after words`() {
        val line = parse("--config", "/a.toml", "run", "--socket=/s", "target")

        assertEquals(listOf("run", "target"), line.words)
        assertEquals("/a.toml", line.value("config"))
        assertEquals("/s", line.value("socket"))
        assertNull(line.passthrough)
    }

    @Test
    fun `an inline value keeps everything after the first equals sign`() {
        assertEquals("a=b", parse("--config=a=b").value("config"))
        assertEquals("", parse("--config=").value("config"))
    }

    @Test
    fun `a separate value is taken verbatim even when it looks like a flag`() {
        assertEquals("--json", parse("--config", "--json").value("config"))
    }

    @Test
    fun `a repeated value flag keeps the last value`() {
        assertEquals("b", parse("--config", "a", "--config=b").value("config"))
    }

    @Test
    fun `repeatable flags keep every value in order`() {
        val line = parse("--output", "a", "x", "--output=b", "--output", "c")

        assertEquals(listOf("a", "b", "c"), line.all("output"))
        assertEquals(emptyList(), line.all("config"))
        assertEquals(listOf("x"), line.words)
    }

    @Test
    fun `switches are on when given and accept boolean values inline`() {
        assertTrue(parse("--json").has("json"))
        assertFalse(parse().has("json"))
        assertTrue(parse("--json=true").has("json"))
        assertFalse(parse("--json", "--json=false").has("json"))
        assertTrue(parse("--json=false").given.contains("json"))
        assertEquals(UsageProblem.SwitchValue("--json", "yes"), problem("--json=yes"))
    }

    @Test
    fun `a switch never takes the next word as its value`() {
        val line = parse("--json", "status")

        assertTrue(line.has("json"))
        assertEquals(listOf("status"), line.words)
    }

    @Test
    fun `aliases report under the canonical name`() {
        val line = parse("--c", "/x")

        assertEquals("/x", line.value("config"))
        assertEquals(setOf("config"), line.given)
    }

    @Test
    fun `everything after the first bare double dash is passthrough`() {
        val line = parse("exec", "--json", "--", "--verbose", "8", "--", "x")

        assertEquals(listOf("exec"), line.words)
        assertTrue(line.has("json"))
        assertEquals(listOf("--verbose", "8", "--", "x"), line.passthrough)
        assertEquals(emptyList(), parse("run", "--").passthrough)
    }

    @Test
    fun `one dash is a word unless the syntax allows single-dash flags`() {
        assertEquals(listOf("-5", "-"), parse("-5", "-").words)

        val line = parse("-json", "-config=/a", "-", with = oneDash)
        assertTrue(line.has("json"))
        assertEquals("/a", line.value("config"))
        assertEquals(listOf("-"), line.words)
        assertTrue(parse("--json", with = oneDash).has("json"))
    }

    @Test
    fun `unknown flags are named as written`() {
        assertEquals(UsageProblem.UnknownFlag("--nope"), problem("--nope=1"))
        assertEquals(UsageProblem.UnknownFlag("-nope"), problem("-nope", with = oneDash))
        assertEquals("unknown flag: --nope", problem("--nope").message)
    }

    @Test
    fun `a value flag at the end needs its value`() {
        assertEquals(UsageProblem.MissingValue("--config"), problem("run", "--config"))
        assertEquals("flag --config needs a value", problem("--config").message)
        assertEquals(UsageProblem.MissingValue("--output"), problem("--output"))
    }

    @Test
    fun `removed flags get their hint`() {
        val problem = problem("--log-dir=/var/log")

        assertEquals(UsageProblem.RemovedFlag("--log-dir", "settings live in the config file"), problem)
        assertEquals("--log-dir is not a flag: settings live in the config file", problem.message)
    }

    @Test
    fun `allowOnly refuses flags the command does not take`() {
        parse("--json", "--config", "a").allowOnly("json", "config")

        val error = assertFailsWith<UsageException> { parse("--all").allowOnly("json") }
        assertEquals(UsageProblem.UnknownFlag("--all"), error.problem)
    }

    @Test
    fun `allowWords refuses extra words and an unwanted passthrough`() {
        parse("status").allowWords(1)
        parse("run", "--", "x").allowWords(1, takesPassthrough = true)

        assertEquals(
            UsageProblem.UnexpectedArgument("extra"),
            assertFailsWith<UsageException> { parse("status", "extra").allowWords(1) }.problem,
        )
        assertEquals(
            "unknown argument: --",
            assertFailsWith<UsageException> { parse("status", "--").allowWords(1) }.message,
        )
    }

    @Test
    fun `a name declared twice is refused`() {
        assertFailsWith<IllegalArgumentException> { CliSyntax(listOf(FlagSpec.switch("a"), FlagSpec.value("b", "a"))) }
    }
}
