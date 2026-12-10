package net.sigmabeta.sage.plugins.components

import com.android.build.api.instrumentation.AsmClassVisitorFactory
import com.android.build.api.instrumentation.ClassContext
import com.android.build.api.instrumentation.ClassData
import com.android.build.api.instrumentation.InstrumentationParameters
import com.android.build.api.instrumentation.InstrumentationScope
import com.android.build.api.variant.KotlinMultiplatformAndroidComponentsExtension
import org.gradle.api.Project
import org.gradle.kotlin.dsl.configure
import org.objectweb.asm.ClassVisitor
import org.objectweb.asm.Opcodes
import org.objectweb.asm.commons.ClassRemapper
import org.objectweb.asm.commons.Remapper

/**
 * Lets the on-device test APK hold test names that DEX below version 040 can't, such as Kotlin's
 * backticked ``fun `two quick turns move two pages`()``.
 *
 * DEX before version 040 (min API below 30) only allows `A-Z a-z 0-9 $ - _` and some non-ASCII
 * ranges in a simple name. A library at minSdk 26 dexes its device-test APK for 26, so D8 rejects
 * the spec methods and the lambda classes named after them. AGP offers no separate minSdk for the
 * device-test APK and dexes it at the library's minSdk, so this renames instead: before D8 runs,
 * every class, method and field name in the device-test component's own classes has each character
 * that DEX 035 rejects replaced with `_`. The library's own classes, its desktop tests and its
 * dependencies are left alone.
 *
 * A renamed test reports under its new name (`two_quick_turns_move_two_pages`), so a single test
 * picked with `-e class Foo#method` needs that name. Two names that differ only in those characters
 * would collide, which D8 reports as a duplicate when the APK is built.
 */
internal fun Project.dexSafeDeviceTestNames() {
    extensions.configure<KotlinMultiplatformAndroidComponentsExtension> {
        onVariants { variant ->
            variant.deviceTests.values.forEach { deviceTest ->
                deviceTest.instrumentation.transformClassesWith(
                    DexSafeNamesVisitorFactory::class.java,
                    InstrumentationScope.PROJECT,
                ) {}
            }
        }
    }
}

/** Rewrites one class's names, and its references to other classes' names, with [dexSafeName]. */
abstract class DexSafeNamesVisitorFactory : AsmClassVisitorFactory<InstrumentationParameters.None> {
    override fun createClassVisitor(classContext: ClassContext, nextClassVisitor: ClassVisitor): ClassVisitor =
        ClassRemapper(nextClassVisitor, DexSafeNameRemapper)

    // Every class: one without a bad name of its own can still call a method that has one.
    override fun isInstrumentable(classData: ClassData): Boolean = true
}

// Invokedynamic names are left alone: they name the interface method a lambda implements (`invoke`),
// while the lambda's own method is reached through its handle, which mapMethodName covers.
private object DexSafeNameRemapper : Remapper(Opcodes.ASM9) {
    override fun map(internalName: String): String =
        internalName.split('/').joinToString("/", transform = ::dexSafeName)

    override fun mapMethodName(owner: String, name: String, descriptor: String): String = dexSafeMemberName(name)

    override fun mapFieldName(owner: String, name: String, descriptor: String): String = dexSafeMemberName(name)
}

/** `<init>` and `<clinit>` are the only names DEX allows angle brackets in. */
private fun dexSafeMemberName(name: String): String = if (name.startsWith('<')) name else dexSafeName(name)

/** [name] with each character DEX 035 rejects in a simple name replaced with `_`; [name] itself if it has none. */
internal fun dexSafeName(name: String): String =
    if (name.all(::isDex035NameChar)) name else name.map { if (isDex035NameChar(it)) it else '_' }.joinToString("")

// SimpleNameChar in the DEX format spec, without the ranges added in version 040 (space, U+00A0,
// U+2000–U+200A, U+202F). Surrogates pass: a pair encodes U+10000–U+10FFFF, which every version allows.
private fun isDex035NameChar(char: Char): Boolean = when (char) {
    in 'A'..'Z', in 'a'..'z', in '0'..'9', '$', '-', '_' -> true
    in '¡'..'῿', in '‐'..'‧', in '‰'..'퟿' -> true
    in '\ud800'..'\udfff', in ''..'￯' -> true
    else -> false
}
