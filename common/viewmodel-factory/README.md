# `:common:viewmodel-factory`

> Opt-in Metro binding container for the `MetroViewModelFactory` behind `metroViewModel<T>()`.

`SageMetroViewModelFactory` takes all three provider maps (plain, assisted and manually-assisted
ViewModels), so one class serves every kind of ViewModel. A binding contributed from a library applies
to every graph that includes it, and apps often have their own factory. So nothing here is
`@ContributesTo`: `ViewModelFactoryBindings` is a plain `@BindingContainer` that a graph lists in
`bindingContainers = [...]` when it wants it. A graph that keeps its own factory does not list it and
cannot get a duplicate-binding error from this module.

## Using it

```kotlin
@DependencyGraph(AppScope::class, bindingContainers = [ViewModelFactoryBindings::class])
interface AppGraph : ViewModelGraph
```

`ViewModelGraph` declares the three (possibly empty) multibinding maps and exposes
`metroViewModelFactory`. ViewModels join the maps with Metro's `@ViewModelKey`,
`@ViewModelAssistedFactoryKey` and `@ManualViewModelAssistedFactoryKey`. The binding is
`@SingleIn(AppScope::class)`.

## Module facts

- **Plugin:** `sage.kmp` + `sage.kmp.js` + `metro` (not `sage.di`: its `sage.common.di` dependency has no version and
  only resolves from an app's composite build, so it cannot be applied inside this repo)
- **Targets:** Android + JVM; JS when built with `-Psage.js`. The tests run on the JVM target
- **Module dependencies:** `api(libs.metrox.viewmodel)`, `implementation(projects.common.di)`
