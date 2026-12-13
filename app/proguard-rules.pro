# R8 rules for the release build (isMinifyEnabled = true, isShrinkResources = true).
#
# Already provided by the libraries' own consumer rules (merged automatically; do not duplicate):
#   - SQLCipher (net.zetetic:sqlcipher-android): keeps net.zetetic.database.** and its native methods.
#   - Room: keeps every RoomDatabase subclass's no-arg constructor (the generated *_Impl class is
#     created by reflection).
#   - DataStore Preferences: keeps its protobuf fields.

# --- Argon2kt -------------------------------------------------------------------------------------
# Ships no consumer rules; its JNI-facing classes rely on @androidx.annotation.Keep. Keep them
# explicitly so a library update that drops the annotation cannot break PIN unlock in release only.
-keep class com.lambdapioneer.argon2kt.Argon2Jni { *; }
-keep class com.lambdapioneer.argon2kt.Argon2JniVerification { *; }
-keep class com.lambdapioneer.argon2kt.ByteBufferTarget { *; }
-keepclasseswithmembernames class com.lambdapioneer.argon2kt.** {
    native <methods>;
}

# --- Logging (security.md §0: never log secrets) ------------------------------------------------
# The app itself has no log calls. Strip verbose/debug/info logging from libraries in release too.
-assumenosideeffects class android.util.Log {
    public static int v(...);
    public static int d(...);
    public static int i(...);
    public static boolean isLoggable(java.lang.String, int) return false;
}
