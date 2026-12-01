# `:common:coroutines-bindings`

> Opt-in Metro binding containers for `SageDispatchers` and the app `CoroutineScope`.

Metro bindings that are contributed to a graph apply to every graph that includes the module,
and apps often already bind their own `SageDispatchers` or scope. So nothing here is
`@ContributesTo`: each container is a plain `@BindingContainer` that a graph lists in
`bindingContainers = [...]` when it wants it. A graph that keeps its own binding simply
does not list the matching container, and cannot get a duplicate-binding error from this module.

## Contents

| Container | Source set | Binds |
| --- | --- | --- |
| `AppScopeBindings` | `commonMain` | `CoroutineScope` from `appCoroutineScope(dispatchers)`: a `SupervisorJob` on the computation dispatcher. Needs a `SageDispatchers` binding in the graph. |
| `AllDefaultDispatcherBindings` | `commonMain` | `SageDispatchers.allDefault()`, for platforms with no blocking IO pool (the browser). |
| `JvmDispatcherBindings` | `jvmSharedMain` (JVM + Android) | `SageDispatchers.jvm()`: `Default` for computation, `IO` for disk and network, `Main` for main. |

All bindings are `@SingleIn(AppScope::class)`.

## Using it

```kotlin
@DependencyGraph(
    AppScope::class,
    bindingContainers = [JvmDispatcherBindings::class, AppScopeBindings::class],
)
interface DesktopGraph
```

An app that already binds its own `SageDispatchers` lists only `AppScopeBindings`, or neither.

## Module facts

- **Plugin:** `sage.kmp` + `sage.kmp.js` + `metro`
- **Targets:** Android + JVM; JS (Node) when built with `-Psage.js`
- **Module dependencies:** `api(projects.common.coroutines)`, `implementation(projects.common.di)`
