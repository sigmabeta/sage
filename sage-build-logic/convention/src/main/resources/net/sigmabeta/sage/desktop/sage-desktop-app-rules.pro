# SAGE's shared ProGuard rules: what the shrunk release packages of every SAGE desktop app need, on top of Compose
# Desktop's own rules and the ones libraries ship. `sage.desktop.app` adds them. An app's own rules go in its
# proguard-rules.pro. Each rule matters only where its library is on the classpath.

# OkHttp probes for these TLS providers and for GraalVM at run time and works without them.
-dontwarn org.conscrypt.**
-dontwarn org.openjsse.**
-dontwarn org.graalvm.nativeimage.**
-dontwarn com.oracle.svm.core.annotate.**

# OkHttp probes for Bouncy Castle too, and PDFBox, from :common:pdf, needs it only for encrypted PDFs.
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
# Its adapter for SLF4J, in an app that does not have that either.
-dontwarn org.apache.commons.logging.impl.Slf4jLogFactory*
# Commons Logging creates its factory by name, without a service file: the one for Log4j's API or for SLF4J in an app
# that has it, or else its own, which creates the adapter for java.util.logging by name.
-keep class org.apache.commons.logging.impl.LogFactoryImpl { public <init>(); }
-keep class org.apache.commons.logging.impl.Jdk14Logger { public <init>(java.lang.String); }
-if class org.slf4j.LoggerFactory
-keep class org.apache.commons.logging.impl.Slf4jLogFactory { public <init>(); }
-if class org.apache.logging.log4j.LogManager
-keep class org.apache.commons.logging.impl.Log4jApiLogFactory { public <init>(); }
# Log4j's API lists its levels with EnumSet, which calls values() by name.
-keepclassmembers enum org.apache.logging.log4j.** { public static **[] values(); }
# ProGuard would print a note about each class kept above in an app without Commons Logging.
-dontnote org.apache.commons.logging.impl.LogFactoryImpl
-dontnote org.apache.commons.logging.impl.Jdk14Logger
-dontnote org.apache.commons.logging.impl.Slf4jLogFactory
-dontnote org.apache.commons.logging.impl.Log4jApiLogFactory
