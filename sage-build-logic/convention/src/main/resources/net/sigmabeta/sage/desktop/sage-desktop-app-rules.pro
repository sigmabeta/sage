# SAGE's shared ProGuard rules: what the shrunk release packages of every SAGE desktop app need, on top of Compose
# Desktop's own rules and the ones libraries ship. `sage.desktop.app` adds them. An app's own rules go in its
# proguard-rules.pro. Each rule matters only where its library is on the classpath.

# OkHttp probes for these TLS providers and for GraalVM at run time and works without them.
-dontwarn org.bouncycastle.jsse.**
-dontwarn org.conscrypt.**
-dontwarn org.openjsse.**
-dontwarn org.graalvm.nativeimage.**
-dontwarn com.oracle.svm.core.annotate.**

# PDFBox, from :common:pdf, needs Bouncy Castle only for encrypted PDFs; it is an optional dependency.
-dontwarn org.bouncycastle.**
# PDFBox calls MethodHandle.invokeExact, whose signature is each call's own, so no declared method matches it.
-dontwarn java.lang.invoke.MethodHandle

# Commons Logging, from PDFBox, has adapters for loggers and servlet containers the app does not have.
-dontwarn org.apache.log4j.**
-dontwarn org.apache.logging.log4j.**
-dontwarn org.apache.log.**
-dontwarn org.apache.avalon.framework.logger.**
-dontwarn javax.servlet.**
-dontwarn jakarta.servlet.**
# This adapter inherits a method from the absent Log4j API, so the lookup in the adapter itself fails.
-dontwarn org.apache.commons.logging.impl.Log4jApiLogFactory$LogAdapter

# ProGuard's optimizer narrows the return types in Okio's multi-file class, and the result fails verification
# (https://github.com/Guardsquare/proguard/issues/533). Compose's rule for it matches only *Kt__* names.
-keep,allowshrinking,allowobfuscation class okio.Okio__* { *; }
