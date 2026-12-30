# Telemetry is shared, self-hosted and silent unless a build is told where to report

Every app built on SAGE needs to know whether its builds crash and which screens get used. One app
built that on `:common:analytics-http`; the others had nothing, or a third-party SDK. We move the
whole pipeline into SAGE: consent, the Install id, crash reports (native crashes and ANRs included),
error Events and the build-side endpoint. Each app sends **Telemetry** to a collector its maintainer
runs, chosen per app, and no third-party SDK is involved.

A build reports only when it is a **Reporting build**: its version is a release (`X.Y.Z`) or a nightly
(`YYMMDD`), as [App versioning](../app-versioning.md) defines them, and it was given an endpoint. A dev
build, or a version that parses as neither, sends nothing even when it was given an endpoint. Local
automated testing must never report, so silence does not depend on people remembering to leave a
setting out:

- The decision is made once, in `TelemetryReporter`, from the version in `AppInfo`, for Android,
  desktop, browser and server alike. It does not depend on `isDebug`, the build type or the endpoint
  alone. A silent build logs once at INFO why nothing is sent; it creates no queue file, makes no
  request, leaves a queue from an earlier reporting build and the stored consent untouched, and its
  crash drain clears the markers so a later build cannot send its crashes. A malformed version is
  silent too.
- The build-time endpoint comes from environment variables only. There is no Gradle property for it,
  because one line in a user-level `gradle.properties` would turn every local build into a
  Reporting build.
- On Android only the `release` build type can carry an endpoint. A `debug` or `benchmark` variant
  gets a blank one even when the variables are set.
- The runtime endpoint of a server uses different variable names from the build-time one. A server
  that starts builds would otherwise pass its own endpoint on to every app it builds or tests. Such
  a server must read its endpoint from its configuration file instead.

Telemetry is on by default, with one switch in the shared settings screen. It is content-free: no
exception message, log text, search text or user content is sent. An app may send names from a
public catalogue it displays, if its privacy policy says so.

## Considered options

- **A third-party SDK** (Firebase Analytics and Crashlytics): rejected. It means third-party
  processing and Android only. It does catch native crashes and ANRs, so the shared crash reporter
  reads both from Android's own exit records (Android 11 and later).
- **Each app keeps its own copy**: rejected. Consent and redaction are the parts that must not
  drift between apps.
- **A runtime check that turns reporting off under test**: rejected as the main guard. It needs every
  harness to be detected, while a missing endpoint fails silent.

## Consequences

- `:common:telemetry` is one module, not the usual `:api`/`:real` pair. The split exists so that an app
  can choose an implementation, and here it must not: consent and redaction are the same everywhere.
  Its fakes are in `:testing:test-support`. `:common:crash` is one module for the same reason.
- Android 8 to 10 report neither native crashes nor ANRs.
- Rotating an app's write token needs a new release of that app, so each app has its own token.
- `:android:analytics` and `:android:firebase` were removed once no app used them.
