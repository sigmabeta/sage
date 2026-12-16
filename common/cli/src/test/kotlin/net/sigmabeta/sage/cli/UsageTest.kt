// Wire and file text reads closer to the real bytes with its escapes visible.
@file:Suppress("StringShouldBeRawString")

package net.sigmabeta.sage.cli

import kotlin.test.Test
import kotlin.test.assertEquals

class UsageTest {
    @Test
    fun `render aligns synopses under the header and appends notes`() {
        val text = Usage.render(
            header = "my-app [flags]",
            synopses = listOf("my-app serve", "my-app status [--json]"),
            notes = listOf("serve runs the service."),
        )

        assertEquals(
            "usage: my-app [flags]\n" +
                "       my-app serve\n" +
                "       my-app status [--json]\n" +
                "\n" +
                "serve runs the service.",
            text,
        )
    }

    @Test
    fun `render without synopses or notes is one line`() {
        assertEquals("usage: my-app <command>", Usage.render("my-app <command>", emptyList()))
    }

    @Test
    fun `unknown tells flags from words`() {
        assertEquals(UsageProblem.UnknownFlag("--x"), Usage.unknown("--x=1"))
        assertEquals(UsageProblem.UnknownFlag("-x"), Usage.unknown("-x"))
        assertEquals(UsageProblem.UnexpectedArgument("frob", "command"), Usage.unknown("frob", "command"))
        assertEquals(UsageProblem.UnexpectedArgument("-"), Usage.unknown("-"))
        assertEquals("unknown command: frob", Usage.unknown("frob", "command").message)
    }

    @Test
    fun `every problem has its default wording`() {
        val cases = mapOf(
            UsageProblem.UnknownFlag("--x") to "unknown flag: --x",
            UsageProblem.MissingValue("--x") to "flag --x needs a value",
            UsageProblem.SwitchValue("--x", "y") to "flag --x takes no value, got \"y\"",
            UsageProblem.RemovedFlag("--x", "see the docs") to "--x is not a flag: see the docs",
            UsageProblem.UnexpectedArgument("y") to "unknown argument: y",
            UsageProblem.Other("custom") to "custom",
        )
        cases.forEach { (problem, message) ->
            assertEquals(message, problem.message)
            assertEquals(message, UsageException(problem).message)
        }
        assertEquals(UsageProblem.Other("plain"), UsageException("plain").problem)
    }
}
