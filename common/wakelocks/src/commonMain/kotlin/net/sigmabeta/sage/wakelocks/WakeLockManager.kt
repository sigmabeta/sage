package net.sigmabeta.sage.wakelocks

/**
 * Keeps the screen on while a screen shows content that should not sleep, such as a document being read.
 *
 * Each caller passes its own small [owner] token, not itself. The latest [keepScreenOn] owns the lock;
 * [allowScreenOff] releases it only when called with that token, so a closing screen cannot switch off
 * the lock a screen opened after it took. Implementations drop the token on release.
 */
interface WakeLockManager {
    fun keepScreenOn(owner: Any)

    fun allowScreenOff(owner: Any)
}

/** Ignores every request, for a platform that has no screen to keep on (the desktop) and for previews. */
class NoopWakeLockManager : WakeLockManager {
    override fun keepScreenOn(owner: Any) = Unit

    override fun allowScreenOff(owner: Any) = Unit
}
