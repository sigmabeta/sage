package net.sigmabeta.sage.host

import sun.misc.Signal
import sun.misc.SignalHandler
import java.io.PrintStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.system.exitProcess

/** The exit code of a second signal that cut a graceful stop short (128 + SIGINT). */
const val EXIT_INTERRUPTED: Int = 130

/** How a signal is spelled in the stop messages. */
enum class SignalNaming {
    /** `SIGINT`, `SIGTERM`. */
    Sig,

    /** `interrupt`, `terminated`: the wording `strsignal` and Go's `os.Signal` use. */
    Described,
    ;

    /** [signal] (the JDK's name, such as `INT`) in this spelling. */
    fun spell(signal: String): String = when (this) {
        Sig -> "SIG$signal"
        Described -> DESCRIBED[signal] ?: signal
    }

    private companion object {
        val DESCRIBED = mapOf("INT" to "interrupt", "TERM" to "terminated")
    }
}

/**
 * What a long-running foreground command does on SIGINT or SIGTERM. The first signal prints
 * `<prefix>: <signal>: <stopping>` and exits with the code [shutdown] returns; a second one while that is running
 * prints `<prefix>: <signal> again: <again>` and halts at once with [EXIT_INTERRUPTED], without running shutdown
 * hooks.
 *
 * [exit] and [halt] are seams for tests; [install] wires [handle] to the JDK's signals.
 */
class ShutdownSignals(
    private val stderr: PrintStream,
    private val prefix: String,
    private val stopping: String,
    private val again: String = "exiting without waiting",
    private val naming: SignalNaming = SignalNaming.Sig,
    private val shutdown: () -> Int,
    private val exit: (Int) -> Unit = { exitProcess(it) },
    private val halt: (Int) -> Unit = { Runtime.getRuntime().halt(it) },
) {
    private val first = AtomicBoolean(true)

    /** Reacts to the signal the JDK names [signal] (such as `INT`). */
    fun handle(signal: String) {
        val name = naming.spell(signal)
        if (first.compareAndSet(true, false)) {
            stderr.println("$prefix: $name: $stopping")
            exit(shutdown())
        } else {
            stderr.println("$prefix: $name again: $again")
            halt(EXIT_INTERRUPTED)
        }
    }

    /**
     * Installs [handle] for SIGINT and SIGTERM. `sun.misc.Signal` is the JDK's only per-signal hook: a shutdown
     * hook cannot tell a first signal from a second.
     */
    fun install() {
        val handler = SignalHandler { signal -> handle(signal.name) }
        Signal.handle(Signal("INT"), handler)
        Signal.handle(Signal("TERM"), handler)
    }
}

/** Blocks the calling thread until the process exits; the signal handlers end it. */
fun awaitShutdown() {
    CountDownLatch(1).await()
}
