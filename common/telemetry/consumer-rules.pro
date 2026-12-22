# Telemetry sends class names: a screen, action or event by its simple name, and an error by the name of
# the class that logged it. Those names must survive obfuscation, or every release would send different,
# meaningless values. Nested classes also need their InnerClasses attribute: without it simpleName
# includes the outer class. Unused classes are still removed.
#
# Don't add allowoptimization: it lets R8 merge classes, and a merged class loses its name.
-keepattributes InnerClasses,EnclosingMethod
-keepnames class * extends net.sigmabeta.sage.appcomm.SageAction
-keepnames class * extends net.sigmabeta.sage.appcomm.SageEvent
-keepnames class * implements net.sigmabeta.sage.analytics.AnalyticsScreenId

# SAGE's own classes that log errors. An app keeps its own; see this module's README.
-keepnames class net.sigmabeta.sage.**
