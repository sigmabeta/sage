# Telemetry sends class names: a screen by its route key's simple name, and an error by the name of the
# class that logged it. Those names must survive obfuscation, or every release would send different,
# meaningless values. Nested classes also need their InnerClasses attribute: without it simpleName
# includes the outer class. Unused classes are still removed.
#
# Don't add allowoptimization: it lets R8 merge classes, and a merged class loses its name.
-keepattributes InnerClasses,EnclosingMethod

# SAGE's own classes. An app keeps its own route keys and the classes that log errors; see this module's README.
-keepnames class net.sigmabeta.sage.**
