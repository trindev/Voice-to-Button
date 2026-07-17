# Project-specific ProGuard/R8 rules. Minification is disabled for the MVP
# release build, but these rules keep the app safe if it is enabled later.

# --- kotlinx.serialization ---
# Keep generated serializers and companion objects used for lookup.
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.**
-keepclassmembers class com.trindev.voicemonitor.** {
    *** Companion;
}
-keepclasseswithmembers class com.trindev.voicemonitor.** {
    kotlinx.serialization.KSerializer serializer(...);
}

# --- OkHttp / Okio ---
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn javax.annotation.**
