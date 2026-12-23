# SAGE's shared R8 rules: what the crash reports and Telemetry of every SAGE app need. `sage.android.app` adds them to
# every minified variant. An app's own rules, such as the names in its own package, go in its proguard-rules.pro.
# `-keepnames` keeps names only: an unused class is still removed.

# Stack traces keep their line numbers. The file names are hidden behind "SourceFile"; the release's mapping.txt
# restores them.
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# What a nested class's simpleName is read from. These keep attributes, not names: a class no keep rule matches is still
# renamed, and simpleName leaves out the outer class only when a plain -keep matches both the outer and the nested class.
-keepattributes InnerClasses,EnclosingMethod

# Crash reports and Telemetry's crash Events name the exception.
-keepnames class * extends java.lang.Throwable

# A Voyager Screen's default key and its saved state use the class name. Matches nothing in an app without Voyager.
-keepnames class * implements cafe.adriel.voyager.core.screen.Screen
