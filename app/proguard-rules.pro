# خزنتي (Khaznati) — offline private vault
# R8/proguard rules. The app keeps no reflection-based serialization beyond Room/Hilt
# (both ship consumer rules), so the default optimize configuration is safe.

# Keep Room generated implementations discoverable by reflection
-keep class * extends androidx.room.RoomDatabase { <init>(); }
-dontwarn androidx.room.paging.**

# Media3 uses some reflection for decoder extensions
-dontwarn androidx.media3.**

# Never log stack traces that might include file paths of vault content in release
-assumenosideeffects class android.util.Log {
    public static int v(...);
    public static int d(...);
}
