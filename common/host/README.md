# `:common:host`

> What a long-running service on a desktop or server OS needs from its host: a single-instance lock beside its
> Unix socket, owner-only files and directories, and a two-stage response to SIGINT and SIGTERM.

A plain-JVM, host-only module with no dependencies.

## Why depend on it

Two copies of a service must never fight over one socket, a crashed copy must never wedge the next one, and a
user pressing Ctrl-C twice must get out at once. The pieces here do that the same way in every service, with the
names and wording left to the app.

## Instance lock

```kotlin
val lock = try {
    InstanceLock.acquire(socket = config.socket, lockFileName = "my-app.lock", owner = "service")
} catch (e: LockedError) {
    fail(e.message) // "another service is running at /run/user/1/my-app.sock (pid 4242)"
}
lock.removeStaleSocket() // only the holder may
// … bind the socket, serve …
lock.close()
```

- The socket's directory is created at mode 0700 (an existing one keeps its mode); the lock file beside the socket
  is mode 0600 and holds the holder's pid.
- The lock is an exclusive, non-blocking `FileChannel.tryLock` (POSIX `fcntl` record lock). The kernel drops it
  when the process dies, so a crash never leaves a stale lock. It does not exclude `flock(2)` locks other programs
  take on the same file.
- A lock already held, by another process or by this one, is a `LockedError` carrying the socket, the pid read
  from the file (0 when unreadable) and the `owner` noun used in its message. The lock file stays after `close`.

## Signals

```kotlin
ShutdownSignals(
    stderr = System.err,
    prefix = "my-app",
    stopping = "stopping the service",
    again = "exiting without waiting",   // the default
    naming = SignalNaming.Sig,           // SIGINT / SIGTERM; Described gives interrupt / terminated
    shutdown = { service.stop(); 0 },
).install()
awaitShutdown()
```

The first SIGINT or SIGTERM prints `my-app: SIGTERM: stopping the service`, runs `shutdown` and exits with its
code. A second one while that runs prints `my-app: SIGINT again: exiting without waiting` and halts at once with
`EXIT_INTERRUPTED` (130), skipping shutdown hooks. `handle(signal)` is the same logic without the JDK hook, and
`exit`/`halt` are constructor seams, so tests never end the JVM.

## Files

`createPrivateDirectory(dir)` (0700, parents included), `ownerOnly(path)` (0600) and `setPermissions(path, "rw-r-----")`.

## Module facts

- **Plugin:** `sage.jvm`, with the Android API check off (POSIX permissions, `fcntl` locks and `sun.misc.Signal`
  are host-only)
- **Targets:** JVM
- **Source sets:** `main`, `test`
- **Dependencies:** none (JDK only); tests use JUnit 4
- **Tests:** lock directory and file modes, pid contents, a second acquire refused with owner and pid, release and
  re-acquire, independent lock names, stale socket removal, existing directory modes, both signal namings, the
  first-signal exit code and the second-signal halt with 130
