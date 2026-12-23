package net.sigmabeta.sage.crash

/**
 * One native frame as a line of a stack, laid out as Android prints it:
 * `#00 pc 000000000004f3a8  libc.so (abort+180)`.
 *
 * What a crashed process had mapped can be any file, and its names can hold any text. So a part that isn't
 * clearly a library or a function is left out, and a frame with neither is not sent: its address says nothing.
 */
internal object NativeFrame {
    /** The line for the frame at [pc] in [path], or null if neither [path] nor [function] can be sent. */
    fun line(index: Int, pc: Long, path: String, function: String, functionOffset: Long): String? {
        val library = library(path)
        val symbol = symbol(function)
        if (library == null && symbol == null) return null
        val offset = if (functionOffset > 0) "+$functionOffset" else ""
        return listOfNotNull(
            "\t#${index.toString().padStart(2, '0')} pc ${pc.toULong().toString(HEX).padStart(PC_DIGITS, '0')} ",
            library,
            symbol?.let { "($it$offset)" },
        ).joinToString(" ")
    }

    /** The file name of [path], never its directory. A library in an APK has a path like `base.apk!libx.so`. */
    private fun library(path: String): String? {
        val name = path.substring(path.lastIndexOfAny(charArrayOf('/', '!')) + 1)
        val isLibrary = when {
            path == VDSO -> true
            LIBRARY_DIRECTORIES.any(path::startsWith) -> FILE_NAME.matches(name)
            else -> LIBRARY_NAME.matches(name)
        }
        return name.takeIf { isLibrary && it.length <= MAX_LENGTH }
    }

    /**
     * The qualified name in [function], without the types of its parameters and templates: `a::B::c` for
     * `a::B<int>::c(char const*) const`. One word is a valid name, as it is for an exception's type.
     */
    private fun symbol(function: String): String? {
        if (isSymbol(function)) return function
        val name = withoutBrackets(function.replace(ANONYMOUS_NAMESPACE, ""))?.removeSuffix(" const")
        return name?.takeIf(::isSymbol)
    }

    private fun isSymbol(text: String) = text.length <= MAX_LENGTH && SYMBOL.matches(text)

    /** [text] without its `(…)` and `<…>` parts, or null if they don't pair up. */
    private fun withoutBrackets(text: String): String? {
        val kept = StringBuilder()
        val open = ArrayDeque<Char>()
        for (char in text) {
            when (char) {
                '(' -> open.addLast(')')
                '<' -> open.addLast('>')
                ')', '>' -> if (open.removeLastOrNull() != char) return null
                else -> if (open.isEmpty()) kept.append(char)
            }
        }
        return kept.toString().takeIf { open.isEmpty() }
    }

    private const val HEX = 16
    private const val PC_DIGITS = 16
    private const val MAX_LENGTH = 256
    private const val VDSO = "[vdso]"
    private const val ANONYMOUS_NAMESPACE = "(anonymous namespace)::"

    // Only the system and the installer write here, so any file name is a library's or a program's.
    private val LIBRARY_DIRECTORIES = listOf(
        "/apex/", "/system/", "/system_ext/", "/product/", "/vendor/", "/odm/",
        "/data/app/", "/data/dalvik-cache/", "/data/misc/apexdata/",
    )

    private val FILE_NAME = Regex("""[A-Za-z0-9_.@+-]+""")

    // Elsewhere it can be the user's file, unless it is named the way a library is.
    private val LIBRARY_NAME = Regex("""lib[A-Za-z0-9_.@+-]+\.so""")

    // `abort`, `a::B::~B`, `a.b.C.<init>`, `_ZN1aEv.__uniq.12`, `f[abi:ne180000]`: no spaces and no paths.
    private val SYMBOL = Regex(
        """[A-Za-z_$][A-Za-z0-9_$-]*(?:\[abi:[a-z0-9]+\])?""" +
            """(?:(?:::~?|\.)[A-Za-z0-9_$][A-Za-z0-9_$-]*(?:\[abi:[a-z0-9]+\])?)*(?:\.<(?:cl)?init>)?""",
    )
}
