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
# Commons Logging creates its default factory and the adapter for java.util.logging by name, without a service
# file. ProGuard would print a note about both rules in an app without the library.
-dontnote org.apache.commons.logging.impl.**
-keep class org.apache.commons.logging.impl.LogFactoryImpl { public <init>(); }
-keep class org.apache.commons.logging.impl.Jdk14Logger { public <init>(java.lang.String); }
