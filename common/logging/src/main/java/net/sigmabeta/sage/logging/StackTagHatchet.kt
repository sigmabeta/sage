package net.sigmabeta.sage.logging

import java.util.concurrent.ConcurrentHashMap
import java.util.regex.Pattern

/**
 * Base for JVM-family Hatchets (desktop, Android) that derive a log tag from the calling stack
 * frame and prefix a fixed-width thread name.
 *
 * Subclasses only say where a finished line goes, in [write]. Nothing is written unless [enabled],
 * but errors (severity >= [Severity.ERROR]) are recorded in [recentErrors] either way, with the raw
 * (unpadded) tag, the real thread name and the wall-clock time. The stack is only walked when a
 * line will be written or recorded.
 *
 * The caller's frame is the first one that is not this class, any of its subclasses (including
 * an app's own, and their nested and anonymous classes), [Hatchet], or any class implementing
 * [Hatchet] (including a decorating Hatchet and its nested and anonymous classes). When no such
 * frame exists the recorded tag is [fallbackTag] and [write] receives a null tag.
 */
abstract class StackTagHatchet protected constructor(
    private val enabled: Boolean,
    private val fallbackTag: String,
    private val stackOf: (Throwable) -> Array<StackTraceElement>,
) : Hatchet {
    protected constructor(enabled: Boolean, fallbackTag: String) : this(enabled, fallbackTag, Throwable::getStackTrace)

    private val errors = RecentErrors()

    override val recentErrors: List<HatchetError>
        get() = errors.snapshot()

    /**
     * Receives a finished line: `<thread> || <message>`, with [tag] padded or ellipsized to
     * [TAG_WIDTH] characters, or null when no caller frame was found. Not chunked or split.
     */
    protected abstract fun write(severity: Int, tag: String?, line: String)

    override fun v(message: String) = log(Severity.VERBOSE, message)

    override fun d(message: String) = log(Severity.DEBUG, message)

    override fun i(message: String) = log(Severity.INFO, message)

    override fun w(message: String) = log(Severity.WARN, message)

    override fun e(message: String) = log(Severity.ERROR, message)

    @Suppress("ThrowingExceptionsWithoutMessageOrCause")
    override fun log(severity: Int, message: String) {
        val recorded = Severity.isRecorded(severity)
        // Resolving the tag walks the stack, so skip it when nothing will use the result.
        if (!enabled && !recorded) return

        val element = stackOf(Throwable()).firstOrNull { !isOwnFrame(it.className) }
        val tagPair = element?.let(::resolveTag)

        if (enabled) {
            write(severity, tagPair?.formatted, "${currentFormattedThreadName()} || $message")
        }

        if (recorded) {
            errors.record(message, tagPair?.raw ?: fallbackTag, Thread.currentThread().name)
        }
    }

    // The concrete class and each of its superclasses up to this one. Frames from these, or from
    // classes nested in (or anonymous inside) them, belong to the logger rather than the caller.
    private val ownClassNames: List<String> = buildList {
        add(Hatchet::class.java.name)
        var type: Class<*>? = this@StackTagHatchet.javaClass
        while (type != null && type != Any::class.java) {
            add(type.name)
            type = type.superclass
        }
    }

    // Per-className cache of whether a frame belongs to the logger, a Hatchet implementer or
    // their nested/anonymous classes. Classes are loaded without initializing so no app static
    // initializer runs just to inspect a stack frame.
    private val ownFrameCache = ConcurrentHashMap<String, Boolean>()

    private fun isOwnFrame(className: String): Boolean = ownFrameCache.getOrPut(className) {
        ownClassNames.any { it == className || className.startsWith("$it$") } || implementsHatchet(className)
    }

    private fun implementsHatchet(className: String): Boolean {
        val type = loadClass(className)
        if (type == null) {
            val outerName = className.substringBeforeLast('$', missingDelimiterValue = "")
            return outerName.isNotEmpty() && implementsHatchet(outerName)
        }
        var enclosing: Class<*>? = type
        while (enclosing != null && !Hatchet::class.java.isAssignableFrom(enclosing)) {
            enclosing = enclosing.enclosingClass
        }
        return enclosing != null
    }

    private fun loadClass(className: String): Class<*>? {
        val loaders = listOf(
            javaClass.classLoader,
            StackTagHatchet::class.java.classLoader,
            Thread.currentThread().contextClassLoader,
        ).distinct()
        return loaders.firstNotNullOfOrNull { loader ->
            try {
                Class.forName(className, false, loader)
            } catch (ignored: ClassNotFoundException) {
                null
            } catch (ignored: LinkageError) {
                null
            } catch (ignored: SecurityException) {
                null
            }
        }
    }

    // Per-thread cache of the padded/ellipsized name so we only rebuild when the thread is
    // renamed (e.g. coroutine dispatchers reusing pool threads with different names).
    private val cachedThreadName = ThreadLocal<Pair<String, String>>()

    private fun currentFormattedThreadName(): String {
        val current = Thread.currentThread().name
        val cached = cachedThreadName.get()
        if (cached != null && cached.first == current) return cached.second
        val formatted = formatFixedWidth(current, THREAD_NAME_WIDTH)
        cachedThreadName.set(current to formatted)
        return formatted
    }

    // Per-className cache of (raw, formatted) tags. `raw` is the bare class name with any
    // anonymous-class suffix stripped; `formatted` is `raw` pad/center-ellipsized to TAG_WIDTH.
    private val cachedTag = ConcurrentHashMap<String, TagPair>()

    private data class TagPair(val raw: String, val formatted: String)

    private fun resolveTag(element: StackTraceElement): TagPair = cachedTag.getOrPut(element.className) {
        val raw = ANONYMOUS_CLASS.matcher(element.className.substringAfterLast('.')).replaceAll("")
        TagPair(raw = raw, formatted = formatFixedWidth(raw, TAG_WIDTH))
    }

    companion object {
        const val TAG_WIDTH = 16
        private const val THREAD_NAME_WIDTH = 16
        private const val ELLIPSIS = "..."
        private val ANONYMOUS_CLASS = Pattern.compile("(\\$\\d+)+$")

        /** Pads [text] to [width], or center-ellipsizes it when longer. */
        fun formatFixedWidth(text: String, width: Int): String = when {
            text.length == width -> text

            text.length < width -> text.padEnd(width)

            else -> {
                val keep = width - ELLIPSIS.length
                val head = (keep + 1) / 2
                val tail = keep / 2
                text.substring(0, head) + ELLIPSIS + text.substring(text.length - tail)
            }
        }
    }
}
