# SAGE

The shared language of apps built on SAGE. An app's own glossary adds the terms of its domain and
uses these with the same meaning.

## Language

### Telemetry

**Analytics**:
The in-process seam through which a screen reports what it showed or did. What happens to a report
is the implementation's choice: log it locally, or hand it to **Telemetry**.
_Avoid_: tracking, instrumentation

**Telemetry**:
The off-device stream of **Events** an app sends to a collector its maintainer runs.
_Avoid_: analytics, reporting, metrics

**Event**:
One typed record in **Telemetry**: what happened, on which build and device, attributed to an
**Install id**. Crashes and logged errors are Events too.
_Avoid_: log line, ping, metric

**Install id**:
A random identifier that names one installation of an app, never a person or a device. Clearing the
app's data replaces it.
_Avoid_: user id, device id

**Session**:
One run of an app from launch to exit, whose id groups the **Events** it sends.
_Avoid_: visit, connection

**Telemetry consent**:
The user's choice, in an app's settings, of whether that installation sends **Telemetry**. A server
has no user to ask, so it has none.
_Avoid_: opt-in, tracking permission

**Reporting build**:
A release or nightly build (as [App versioning](docs/app-versioning.md) defines them) that was given
somewhere to send **Telemetry**. A dev build, and any version that is neither a release nor a
nightly, is silent even with an endpoint.
_Avoid_: production build, telemetry build

**Server metrics**:
The numeric series a server exposes about its own requests and process, collected by whoever runs
it. They are not **Telemetry**.
_Avoid_: telemetry, stats

### Level Bar

**Level Bar**:
A bar that shows one to three **Levels** against a shared start and end value, so their sizes can be
compared at a glance.
_Avoid_: progress bar, gauge, fillable bar

**Level**:
One named value on a **Level Bar**, measured from the bar's start. Levels overlap rather than add up,
and are declared in priority order: a higher-priority Level covers a lower-priority one.
_Avoid_: filling, segment, layer

**Excess**:
The part of a **Level** beyond a visible lower-priority Level, or beyond the bar's end value.
_Avoid_: overflow, overage
