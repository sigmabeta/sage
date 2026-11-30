# Play Console's edge-to-edge check looks for androidx.activity.EdgeToEdge.enable by name in the DEX.
# R8 otherwise inlines and renames it, and Play reports "Edge-to-edge may not display for all users".
-keep class androidx.activity.EdgeToEdge {
    public static void enable(...);
}
