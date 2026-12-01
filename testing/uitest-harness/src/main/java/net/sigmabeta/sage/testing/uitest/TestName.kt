package net.sigmabeta.sage.testing.uitest

/**
 * Names the running test from [stack], the stack of the call into the harness, for use as a file name.
 *
 * The test is the innermost method with a test annotation, so an app's own entry point and any helper
 * between the test and the harness need no list to be skipped. Without one, it is the harness's caller.
 */
internal fun testNameFrom(stack: List<StackTraceElement>): String {
    val callers = stack.drop(stack.indexOfLast { it.className == ENTRY_POINT_CLASS } + 1)
    val test = callers.firstOrNull { it.isTestMethod() } ?: callers.firstOrNull()
    val name = test?.let { "${it.className.substringAfterLast('.')}.${it.methodName}" } ?: "ui-test"
    return name.replace(FILENAME_UNSAFE, "_")
}

// By the annotation's simple name, so that the module does not choose an app's test framework:
// `Test` in all of them, and JUnit 5's `ParameterizedTest` and `RepeatedTest`.
private fun StackTraceElement.isTestMethod(): Boolean = runCatching {
    val loader = Thread.currentThread().contextClassLoader ?: SageUiTest::class.java.classLoader
    Class.forName(className, false, loader).declaredMethods
        .filter { it.name == methodName }
        .any { method -> method.annotations.any { it.annotationClass.java.simpleName.endsWith("Test") } }
}.getOrDefault(false)

private const val ENTRY_POINT_CLASS = "net.sigmabeta.sage.testing.uitest.RunSageUiTestKt"
private val FILENAME_UNSAFE = Regex("[^A-Za-z0-9._-]")
