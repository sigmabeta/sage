# `scripts/check-r8-keepnames.sh`

Fails when the R8 mapping of an app's release build shows a first-party class renamed. A renamed class
is a silent Telemetry regression: SAGE's `StackTagHatchet` derives a log tag from the class name on the
calling frame, so it becomes an error event's `operation` and a crash report's recent-error tag. R8
will drop or rename any class its keep rule does not cover, and the build stays green.

## What it checks

The script reads one or more R8 mapping files and checks the class lines whose original name starts
with the app's package prefix. A mapping's class lines start in column 0 as
`original.Name -> mapped.Name:`; indented member and field lines are ignored. A first-party class is
compliant when:

- its target is its own name (the keep rule held);
- R8 removed it (`R8$$REMOVED$$CLASS$$<n>`); or
- it is synthetic (the original contains `$$ExternalSynthetic`).

Anything else is a renamed class and fails the check. Classes outside the package prefix are ignored,
so a renamed library class does not fail it. Both plain and gzipped mappings are read, detected by
content rather than extension.

## Running it

```sh
sage/scripts/check-r8-keepnames.sh --package <prefix> <mapping.txt[.gz]>…
```

| Argument | Meaning |
|---|---|
| `--package <prefix>` | Required. The app's first-party package prefix, such as `com.example.app.`; a trailing dot is added when missing. |
| `<mapping…>` | One or more R8 mapping files, plain or gzipped. Shell globs may supply the release build's files. |
| `-h`, `--help` | Print the usage. |

For example, an app whose Android module is `apps/android` and whose release APKs are collected with
SAGE's `collectReleaseApks` has its mappings under `apps/android/build/outputs/release-apks/`:

```sh
sage/scripts/check-r8-keepnames.sh --package com.example.app. \
  apps/android/build/outputs/release-apks/example-app-*-mapping.txt*
```

Exit status: `0` no first-party class renamed, `1` one or more renamed (the first 20 are listed with
their file, then the total), `2` a usage or read error (no package prefix, no mapping, a missing file,
or a file that is not a mapping).

## From `verify.sh`

Run the check in the same task that builds the release APKs, after that build succeeds, so it reads the
mapping from this build and not a stale one:

```bash
verify_apk() {
  ./gradlew :apps:android:collectReleaseApks "${VERIFY_GRADLE_FLAGS[@]}" || return
  sage/scripts/check-r8-keepnames.sh --package com.example.app. \
    apps/android/build/outputs/release-apks/example-app-*-mapping.txt*
}
```

Give it its own row in the `verify.sh` task table, for example `"apk|fn|verify_apk"`. A failed build
returns before the check, because there is no new mapping to read; a mapping missing after a successful
build fails the check with exit 2, so a broken build cannot pass silently.

## From CI

Run the same command after the CI step that builds and uploads the release mapping, so a failing check
still leaves the mapping downloadable for the fix:

```yaml
- name: Check that R8 kept first-party class names
  run: |
    sage/scripts/check-r8-keepnames.sh --package com.example.app. \
      apps/android/build/outputs/release-apks/example-app-*-mapping.txt*
```

An app using a reusable workflow runs it in that workflow's script step, or in its own CI job after the
release APK build.

## Tests

`scripts/tests/check-r8-keepnames-test.sh` runs the script against mapping fixtures: kept, removed and
synthesized classes; a renamed first-party class and the 20-line report cap; a renamed library class;
a gzipped mapping; a non-mapping file; and the package prefix and mapping path arguments and usage
errors. It needs no build, device or network.

```sh
/bin/bash scripts/tests/check-r8-keepnames-test.sh
```
