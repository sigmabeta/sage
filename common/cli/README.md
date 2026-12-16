# `:common:cli`

> A small, schema-driven command-line parser: declare the flags, parse, then let each command say which flags
> and how many words it takes.

A plain-JVM module with no dependencies. Command dispatch, validation of values and the usage text's content stay
in the app.

## Why depend on it

Hand-rolled parsers drift: one accepts `--flag=value` and another does not, one allows flags after the command and
another does not, and each words its errors differently. This one fixes the syntax and gives every problem a typed
`UsageProblem`, so an app keeps its own wording without re-implementing the rules.

## Using it

```kotlin
val syntax = CliSyntax(
    flags = listOf(
        FlagSpec.value("config", "c"),     // --config path, --config=path, --c path
        FlagSpec.switch("json"),           // --json, --json=false
        FlagSpec.repeatable("output"),     // --output a --output b
    ),
    singleDash = false,                    // true: -config also works
    removed = mapOf("log-dir" to "settings live in the config file"),
)

val line = try {
    syntax.parse(args.toList())
} catch (e: UsageException) {
    System.err.println("my-app: ${e.message}")
    System.err.println(Usage.render("my-app [flags] <command>", listOf("my-app run <target> [--output <path>]...")))
    exitProcess(2)
}
when (line.words.firstOrNull()) {
    "run" -> {
        line.allowOnly("config", "json", "output")
        line.allowWords(2, takesPassthrough = true)
        run(target = line.words[1], outputs = line.all("output"), extra = line.passthrough.orEmpty())
    }
    else -> throw UsageException(Usage.unknown(line.words.firstOrNull().orEmpty(), "command"))
}
```

## Syntax

| Input | Result |
| --- | --- |
| `--name value`, `--name=value` | a value flag; a repeat replaces the value. The separate value is taken verbatim, even if it starts with `-` |
| `--name` | a switch is on; `--name=true`/`false` (and `1 t T TRUE True`, `0 f F FALSE False`) set it either way |
| repeatable flags | every value kept in order (`all(name)`) |
| words | positional, in order; flags may come before, between or after them |
| `--` | everything after the first bare `--` is `passthrough`, untouched; null when absent |
| `-name` | a flag only with `singleDash = true`; otherwise a word. A lone `-` is always a word |
| aliases | reported under the canonical name |

## Problems

`UsageException.problem` is one of `UnknownFlag(flag)`, `MissingValue(flag)`, `SwitchValue(flag, value)`,
`RemovedFlag(flag, hint)`, `UnexpectedArgument(argument, kind)` or `Other(message)`, each with a default `message`
(`unknown flag: --x`, `flag --x needs a value`, `--log-dir is not a flag: <hint>`, `unknown argument: y`). Flags are
named as the user wrote them, without any `=value`.

`Usage.render(header, synopses, notes)` gives `usage: <header>` with the synopses aligned under it and the notes
after a blank line; `Usage.unknown(arg, kind)` picks the problem for an unexpected word or flag.

## Module facts

- **Plugin:** `sage.jvm` (Android API check on: pure string work)
- **Targets:** JVM
- **Source sets:** `main`, `test`
- **Dependencies:** none; tests use JUnit 4
- **Tests:** both value spellings and their position, verbatim separate values, last-wins and repeatable values,
  switch values, aliases, passthrough, single-dash on and off, every problem and its wording, `allowOnly` and
  `allowWords`, duplicate declarations, usage rendering
