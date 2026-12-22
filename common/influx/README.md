# `:common:influx`

> Write metrics to InfluxDB 2: a point model, the line-protocol encoder, and a token-file write transport that
> never leaks the token or the destination's address into a failure.

A plain-JVM, host-only module with no dependencies. What to measure, how a result document maps to points, retry
and buffering policy, and queries or deletes are the app's.

## Why depend on it

Line protocol has sharp edges (escaping differs between measurements, keys and string values; float spelling must
read back exactly; a token must not end up in a log). These are solved once here.

## Using it

```kotlin
val point = Point(
    measurement = "my_app_runs",
    tags = mapOf("host" to "build-1", "kind" to "scheduled"),
    fields = mapOf("seconds" to FieldValue.FloatValue(12.5), "ok" to FieldValue.BooleanValue(true)),
    time = Instant.now(),
)
val writer = JdkInfluxWriter(InfluxDestination("http://influx:8086", "my-org", "my-bucket"), tokenFile)
when (val outcome = writer.write(LineProtocol.lines(listOf(point)))) {
    WriteOutcome.Sent -> Unit
    is WriteOutcome.Failed -> log.warn("metrics not written: ${outcome.reason}")
}
```

## Encoding

`LineProtocol.encode(point, order)` writes `measurement,tag=value field=value <ns timestamp>`.

- **Order.** `KeyOrder.Sorted` (default) sorts tags and fields by key; `KeyOrder.AsGiven` keeps the maps' order,
  for output that must match a fixed layout byte for byte.
- **Tags.** A tag with an empty value is left out.
- **Escaping.** Measurements escape backslash, comma and space; tag keys, tag values and field keys also escape
  `=`. A line break, which line protocol cannot carry there, becomes a space. String field values are
  double-quoted with backslash and `"` escaped.
- **Values.** Integers get the `i` suffix; booleans are `true`/`false`; floats use `formatFloat`, Python's
  `repr(float)` spelling: the shortest digits that read back, fixed notation with a decimal point for decimal
  exponents -4 to 15 (`12.0`, `0.0001`), scientific with a signed two-digit-minimum exponent outside (`1e-05`,
  `1.5e+16`). Float fields must be finite.
- **Time.** Nanoseconds since the epoch; `Point.instantOfNanos` builds the instant from a nanosecond count.

## Writing

`JdkInfluxWriter` posts to `InfluxDestination.writeEndpoint()` (`/api/v2/write?org=…&bucket=…&precision=ns`) with
`Authorization: Token <token>`, using the JDK's `java.net.http` client (5 s connect, 10 s per request by default).

- The token is read from `tokenFile` (trimmed) at every write, so rotating it needs no restart, and is never kept.
  A missing, unreadable or blank file is `Failed("cannot read the token file <path>", kind = TokenUnreadable)`,
  and nothing is sent.
- Any 2xx is `Sent`. A non-2xx is `Failed("HTTP <status>", status, detail, Rejected)`, where `detail` is the first
  500 characters of the answer. InfluxDB's answer can quote the rejected line, so `detail` is kept out of `reason`.
- An I/O failure, timeout or interrupted send is `Failed(<exception class name> or "interrupted", kind = Transport)`:
  the exception's message could name the address.
- `Failed.kind` is a `WriteFailureKind` (`TokenUnreadable`, `Transport`, `Rejected`) so a caller can branch on the
  outcome without matching `reason` text. It is the last constructor parameter and defaults to `Transport`.

`InfluxDestination` also builds the query and delete endpoints, and `InfluxWriter` is the seam tests fake.

## Module facts

- **Plugin:** `sage.jvm`, with the Android API check off (`java.net.http` is not on Android)
- **Targets:** JVM
- **Source sets:** `main`, `test`
- **Dependencies:** none (JDK only); tests use JUnit 4 and the JDK's built-in HTTP server
- **Tests:** sorted and given order, empty tags, every escaping rule, string quoting, a float table against
  Python's spelling, field kinds, point validation, nanosecond round trip, endpoint encoding, the request a write
  sends, the token re-read per write, missing and blank tokens, a rejected write's status, detail and kind, a
  refused connection whose reason names neither token nor address and whose kind is `Transport`, and a failed
  outcome's default `Transport` kind
