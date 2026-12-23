# Telemetry sends class names: a screen by its route key's simple name, and an error by the name of the
# class that logged it. Those names must survive obfuscation, or every release would send different,
# meaningless values. Unused classes are still removed.
#
# A nested class's simpleName leaves out the outer class only if the attributes below are kept and the
# outer class is still in the app: R8 drops the link with a removed one. SAGE's nested actions and events
# extend their outer class, so it stays. An app's route keys may not; see this module's README.
#
# Don't add allowoptimization: it lets R8 merge classes, and a merged class loses its name.
-keepattributes InnerClasses,EnclosingMethod

# SAGE's own classes. An app keeps its own route keys and the classes that log errors; see this module's README.
-keepnames class net.sigmabeta.sage.**
