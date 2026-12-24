# SAGE: Sigmabeta App Generalization Engine

SAGE is the shared foundation for Kotlin Multiplatform apps that run on Android, desktop and the web
from one codebase. An app built on SAGE starts with its build, its infrastructure, its common UI and
its release tooling already done, and spends its own code on what makes it different.

## Why build on SAGE

- **The build is already written.** Convention plugins set up Android libraries and apps, multiplatform
  modules, Compose, Metro dependency injection, detekt, ktlint, screenshot tests, browser apps and
  their servers. Most module build files are two plugin lines and a dependency list, and one shared
  version catalog keeps every app on the same library versions.
- **Screens are written once.** Shared list, grid and search screens, a renderer for every list row
  type, themes, typography, icons and strings work the same on Android, desktop and in the browser.
- **Infrastructure sits behind interfaces.** Logging, analytics, storage, connectivity, coroutines,
  navigation, image loading, time and performance monitoring each come as an interface, a real
  implementation per platform and a fake for tests.
- **Testing and measurement are built in.** A Paparazzi screenshot harness with a diff review tool, UI
  tests whose specs run both headless on the desktop and on a phone, a macrobenchmark harness for
  scrolling and startup, and fakes for unit tests.
- **Releases are consistent.** Every app is versioned the same way on every platform, in one of three
  modes: a release from a strict version tag, a dated nightly that installs beside it, or a dev
  build. Reusable GitHub Actions workflows cut the release, publish it, build nightlies and promote
  Play releases, and a shared CI setup action and `verify.sh` runner mean each app's CI is a short
  table of tasks.
- **There is nothing to publish.** An app includes SAGE as a git submodule and a Gradle composite build.
  It pins the exact SAGE commit it builds against, and a change to SAGE is an ordinary source change the
  app compiles directly.

[sage-sample](https://github.com/sigmabeta/sage-sample) is the smallest complete app built on SAGE,
and the reference for how an app is put together.

## Add SAGE to an app

1. Add SAGE as a submodule:

   ```bash
   git submodule add git@github.com:sigmabeta/sage.git sage
   ```

2. Apply SAGE's settings plugin and include its builds in `settings.gradle.kts`. The plugin sets up
   the library repositories, the `libs` version catalog and the Android SDK path:

   ```kotlin
   pluginManagement {
       repositories {
           google()
           mavenCentral()
           gradlePluginPortal()
       }
       includeBuild("sage/sage-build-logic/sage-settings")
   }

   plugins {
       id("sage.settings")
   }

   includeBuild("sage/sage-build-logic")
   includeBuild("sage")
   ```

3. Apply a convention plugin in a module and depend on SAGE modules through the catalog:

   ```kotlin
   plugins {
       alias(libs.plugins.sage.kmp)
   }

   dependencies {
       implementation(libs.sage.common.logging)
   }
   ```

4. Clone with `git clone --recurse-submodules`, and have CI check out submodules before running
   Gradle.

[Consuming SAGE](docs/consuming-sage.md) has the complete setup, including the root build file, CI
and updating SAGE later.

## Documentation

| Document | Covers |
|----------|--------|
| [Consuming SAGE](docs/consuming-sage.md) | Full setup for an app, CI, Android SDK packages, composite build notes |
| [Modules](docs/modules.md) | Every library module and its coordinates |
| [Convention plugins](docs/convention-plugins.md) | Each plugin and what it configures |
| [App versioning](docs/app-versioning.md) | Version names and codes from git tags |
| [Releasing](docs/releasing.md) | The `main`/`release` branch model, strict tags, the release, nightly and Play promotion workflows |
| [Detekt rules](docs/detekt.md) | SAGE's shared rule set and the move to detekt 2 |
| [Warnings as errors](docs/warnings-as-errors.md) | Failing the build on warnings, and updating an app for it |
| [Developing SAGE](docs/developing-sage.md) | Requirements, the verification gate and scripts for working on SAGE itself |
| [CI workflows](.github/README.md) | The shared setup action and reusable workflows |
| [Developer scripts](scripts/README.md) | The scripts every app exposes under `scripts/` |
| [Coding standards](CODING_STANDARDS.md) | Architecture rules for code built on SAGE |
| [UI guidelines](docs/ui-guidelines.md) | Screen scaffold, top bar, list-row and component rules for SAGE apps |
