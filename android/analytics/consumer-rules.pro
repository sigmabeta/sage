# FirebaseAnalyticsImpl reports actions and events by their class's simpleName, so those names must
# survive obfuscation or every release would log different, meaningless values. Nested classes also
# need their InnerClasses attribute: without it simpleName includes the outer class.
-keepattributes InnerClasses,EnclosingMethod
-keepnames class * extends net.sigmabeta.sage.appcomm.SageAction
-keepnames class * extends net.sigmabeta.sage.appcomm.SageEvent
