# `:common:notif`

> A persisted list of in-app notifications, kept in `Storage`, with the app's own title and category types.

`NotifManager<T, C>` exposes a `StateFlow` of the active notifications and adds or removes them by
id. `StorageNotifManager` is the implementation: it keeps the set as one JSON string under a
storage key the app chooses. Exists so each app does not rewrite the load, merge and write-through
logic, which is easy to get wrong (see "Behaviour").

## Contents

| File | What it is |
| --- | --- |
| `Notif.kt` | `Notif<T, C>`: `id`, `title`, `description`, `category`, `isOneTime`, `actionLabel`, `action` (a `GenericAction`). |
| `NotifState.kt` | `NotifState<T, C>`: the map of notifications by id. |
| `NotifManager.kt` | The interface: `notifState`, `addNotif`, `removeNotif`. |
| `StorageNotifManager.kt` | The `Storage`-backed implementation. |

## Using it

`T` (title) and `C` (category) are the app's types, usually `@Serializable` enums. The app passes
their serializers, and the storage key, which is part of its stored data and must not change.

```kotlin
val notifs: NotifManager<MyStringId, MyCategory> = StorageNotifManager(
    storage = storage,
    scope = appScope,
    hatchet = hatchet,
    storageKey = "notif.state",
    titleSerializer = MyStringId.serializer(),
    categorySerializer = MyCategory.serializer(),
)
notifs.addNotif(Notif(id = 1L, title = MyStringId.SOME_TITLE, description = "...", category = MyCategory.INFO))
```

The scope must outlive the manager. For tests, use a fake `NotifManager` or a `StorageNotifManager`
over an in-memory `Storage`.

## Behaviour

- **In-memory state is authoritative.** `addNotif` and `removeNotif` change `notifState` at once.
  Storage is read once, at startup, and never again.
- **Startup.** The first emission of the stored value is the load. One-time notifications in it are
  dropped. Notifications added while loading are kept, and ones removed while loading stay removed.
  Nothing is written unless the load changed something. Later emissions are ignored, so a
  backend that emits an empty value first and the data afterwards loses the data.
- **Writes wait for the load**, so an early add cannot replace stored notifications not yet read.
  After that the latest state is saved from one coroutine, so changes made in the same tick are
  saved as one write. This matters on backends where saves may become visible late or land out of
  order (see `:common:storage:common`): the stored copy is only ever a full snapshot, never a
  partial update. With a scope whose dispatcher runs inline, each change is its own write, and
  nothing here can reorder those.
- **Thread-safe.** Adds and removes may come from any thread. The notifications and the ids removed
  while loading change in one atomic step, and `notifState` always shows the latest.
- **Failures never reach the caller.** A read or decode failure is logged and the manager starts
  empty; the stored value is left untouched until the next add or remove, which writes the
  in-memory state over it. An unknown enum name in stored data counts as a decode failure. A failed
  save is logged, the state is kept and the next change saves again.

## Stored format

One JSON object, `{"notifs":{"<id>":{...}}}`, with notifications under their id. A notification has,
in this order, `id`, `title`, `description`, `category`, `isOneTime`, `actionLabel`, `action`; `title`
and `category` are the app's serialized values (an enum is its name).

- **Reading** accepts `isOneTime`, `actionLabel` and `action` being absent (defaults `false`, `""`,
  `null`) and ignores keys it does not know, in any order. So the output of an older writer that
  had only `id`, `title`, `description`, `category`, and optionally `isOneTime`, decodes unchanged,
  as does one with `actionLabel` and `action`.
- **Writing** includes every key, defaults too. A reader that requires `isOneTime` or `actionLabel`
  can then decode what this module writes, and one that ignores unknown keys can ignore the rest.
  `StorageNotifManagerTest` pins both shapes as fixtures and the written form as a golden.

## Module facts

- **Plugin:** `sage.kmp` + `sage.kmp.js` + `kotlin.serialization`
- **Targets:** Android + JVM; JS (Node) when built with `-Psage.js`
- **Source sets:** `commonMain`; `commonTest`, `jvmSharedTest`
- **SAGE/module dependencies:** `:common:appcomm`, `:common:logging`, `:common:storage:common` (all `api`)
- **Libraries:** `kotlinx-serialization-core` (`api`), `kotlinx-serialization-json`
- **Tests:** `StorageNotifManagerTest`, over a fake `Storage` that can hold back the first read, delay
  saves and land them out of order, and fail; no real time. `StorageNotifManagerReentrancyTest` and
  `StorageNotifManagerStressTest` (JVM and Android host) use real threads to hunt races.
