# sage-settings

The `sage.settings` settings plugin: the part of `settings.gradle.kts` every SAGE app repeats. It is a
build of its own, not a project of `sage-build-logic`, because an app includes it through
`pluginManagement`, and Gradle offers a build included that way only to builds that include it the same
way. The convention plugins have to stay visible to SAGE's own build and to an app's `build-logic`.

## Use

```kotlin
pluginManagement {
    // Listed here because sage.settings itself brings the Android and Kotlin plugins, before it can add repositories.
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

rootProject.name = "my-app"
include(":apps:android")
```

There is no catalog alias: the plugin is what creates the catalog, so it resolves before any catalog exists.

## Android and Kotlin plugins

`sage.settings` puts the Android Gradle plugin and the Kotlin Gradle plugin on the settings classpath, at the catalog's
versions. It does not apply them.

**Why.** Gradle keeps the result of processing a library (unpacking an AAR, dexing a jar) under a key that includes the
class loader of the plugin doing it, parents included. A plugin declared in the root build script sits below the `libs`
and `projects` accessors Gradle generates, so every new module and every catalog edit changed the key, and Gradle
processed and stored every library again. Loaded from the settings, the plugins sit above the accessors, and the
modules of every app with the same `sage-settings` build, and SAGE's modules inside it, share one key. The two
build-logic builds are not covered: their Kotlin plugin comes from `kotlin-dsl`, below their own accessors, so a
catalog edit still processes their few libraries again.

**What follows.**

- The app lists the plugin repositories itself, as above: Gradle resolves the plugins before this one runs. Without
  `google()` the build fails with `Could not find com.android.tools.build:gradle:<version>`.
- The catalog aliases `android-application`, `android-library`, `android-test`, `kotlin-jvm` and `kotlin-multiplatform`
  have no version. The one source is `androidGradlePlugin` and `kotlin` under the catalog's `[versions]`. Naming a
  version for one of these plugins fails with "already on the classpath with an unknown version".
- Everything on this build's runtime classpath, its own code included, is part of every key. A change here makes each
  app process its libraries once more, so keep the dependencies and the code small. Paparazzi, Compose, Metro and
  anything else that compiles against the Android or Kotlin plugins belongs in `:convention`, below them.
- A local build run with `--scan` may process the libraries again: Gradle then puts the Develocity plugin at another
  place on the classpath, which changes the key.

`sage.build.settings` is for SAGE's own settings only: it loads the same classpath and adds the `sageSettings`
extension. It does nothing else described below: no repositories, catalog, project accessors or copy, and no remote
cache from the environment.

## What it does when applied

| Setting | Value |
|---|---|
| `sage/local.properties` | A copy of the app's `local.properties`, so SAGE's Android modules find `sdk.dir`. Made only when the app has the file and SAGE has none; an existing copy is never changed. It is made before the settings script continues, and again whenever Gradle reuses a configuration cache entry, without making that entry stale. |
| Plugin repositories | Google, Maven Central, then the Gradle plugin portal, in that order, unless the app's `pluginManagement` lists its own, as it must (above): then exactly the app's list, in its order. Keep this order there. The portal comes last because Gradle reads a module's metadata from the first repository that has it and does not fall back to the next one when that repository then fails to serve the jar; the portal proxies Kotlin artifacts it can fail to serve. |
| Library repositories | Google and Maven Central; the app's own follow them. A repository declared in a project fails the build (`FAIL_ON_PROJECT_REPOS`). |
| Catalog | `libs`, from `sage/gradle/libs.versions.toml`. An app adds its own catalogs under other names. |
| Project accessors | `TYPESAFE_PROJECT_ACCESSORS` (`projects.features.home`). |

| Remote build cache | Only when a URL is configured; see below. With none, nothing changes. |

It does not include builds or projects, and does not touch the local build cache.

## Remote build cache

The URL comes from the environment, never from code:

1. the `GRADLE_CACHE_URL` environment variable (CI sets it from a repository variable), else
2. the `sage.buildCache.url` Gradle property, for a developer machine. Put it in `~/.gradle/gradle.properties`, not in
   the app's own `gradle.properties`:

   ```properties
   sage.buildCache.url=https://cache.example/cache/
   ```

A blank value counts as unset. With either set, every build reads the HTTP cache at that URL anonymously. A build
pushes only when `CI` is set and `GRADLE_CACHE_PASSWORD` holds the write password; the user is `GRADLE_CACHE_USER`, or
`ci` when that is unset or blank. The password is never printed. A local build therefore only reads, even with the
password in its environment.

`sageSettings { remoteBuildCache(url) }` still works, with the same push rules, but a configured URL wins over its
argument: variable, then property, then the call. An app can drop the call once its CI sets `GRADLE_CACHE_URL`.

## Opt-in

```kotlin
sageSettings {
    publishBuildScansOnCi()
}
```

- `publishBuildScansOnCi()` applies Develocity, accepts the terms of the free public Build Scan service
  (scans.gradle.com) and publishes a scan of every build that runs with `CI` set, tagged `CI`. A local
  build publishes nothing unless it runs with `--scan`. A public scan shows the build's tasks,
  dependencies and console output to anyone with its link: leave this off in a private repository.
- `remoteBuildCache(url)` is the older, explicit form of the remote cache above, kept for apps that still call it.

## Tests

`src/test` runs real builds through Gradle TestKit: the copy and its effect on the configuration cache,
repositories, catalog and accessors, where the Android and Kotlin plugins load from, and the remote cache (from the variable, the property and the call) and the Build Scan opt-in against a recording HTTP server on the loopback
interface, so no test publishes a scan or reaches a real cache. SAGE's `buildLogicCheck` runs them
(`./gradlew buildLogicCheck`); this build is included only when SAGE is the root build.
