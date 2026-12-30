# `:common:atomic-files`

> Write a file so a reader sees the old content or the new content, never half of it.

A plain-JVM module with no SAGE and no third-party dependencies. Desktop, CLI and
server code use it directly; a multiplatform module depends on it from `jvmMain`,
or from `jvmSharedMain` if Android needs it too (it is not a `commonMain` dependency).

## Contents

| File | What it is |
| --- | --- |
| `AtomicFiles.kt` | `write(target, bytes or text, permissions?)` and `replace(tmp, target)`. |
| `FileMover.kt` | The filesystem operations used (`Files` by default); a seam for tests. |

## How it works

1. A temporary file (`.tmp-<uuid>`) is created exclusively in the target's own directory (a name clash retries), so the final move never crosses a filesystem.
2. The content is written, then the optional POSIX permissions are applied to the temporary file, so the target is never visible with the wrong access. A filesystem without POSIX attributes skips this step.
3. The file moves over the target with `ATOMIC_MOVE`. If the filesystem throws `AtomicMoveNotSupportedException`, it moves with a plain `REPLACE_EXISTING` instead.
4. The temporary file is deleted if it still exists. If cleanup fails with an `IOException` after a successful move, the call still succeeds and may leave a temporary file behind. If staging or the move fails, the call leaves the old target as it was and throws that exception, with any cleanup `IOException` attached as suppressed. Other exceptions propagate.

**File mode.** With no `permissions`, the file is created like any ordinary new file, so it gets the mode the process umask gives (typically 0644), the same as `File.createTempFile` or `Files.createFile`. With `permissions`, the temporary file is created owner-only (0600) and the requested permissions are applied before the move. If the filesystem rejects the change (some network and FUSE mounts), the write goes on and the file stays owner-only, so nobody else gets access that was not asked for.

A reader that already has the old file open keeps its handle and its bytes.

## Using it

```kotlin
AtomicFiles.write(path, json, permissions = PosixFilePermissions.fromString("rw-r--r--"))

// When something else produces the temporary file:
AtomicFiles.replace(staged, target)
```

## Module facts

- **Plugin:** `sage.jvm`
- **Targets:** JVM only, so desktop, CLI and server code can use it directly; a KMP module depends on it from
  `jvmMain` or `jvmSharedMain`
- **Source sets:** `main`, `test`
- **Dependencies:** none (leaf); tests use JUnit 4
