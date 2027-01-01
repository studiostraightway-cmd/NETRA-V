# Add project specific ProGuard rules here.
# You can control the set of applied configuration files using the
# proguardFiles setting in the build.gradle.
#
# For more details, see
#   http://developer.android.com/guide/developing/tools/proguard.html

# Concord exposes an Android/JNI bridge and callback interfaces to native code.
# Keep these names and members stable so JNI lookups/callback dispatch are not obfuscated.
-keep class com.yalda.vpn.** { *; }
-keep class com.example.core.ConcordSession { *; }
-keep class com.example.core.ConcordNativeBridge { *; }

# Room discovers its generated implementation by convention/reflection.
-keep class * extends androidx.room.RoomDatabase { *; }


# OkHttp probes these optional TLS providers reflectively. Android uses its platform
# TLS provider; these integrations are not bundled runtime dependencies for this app.
-dontwarn org.bouncycastle.jsse.**
-dontwarn org.conscrypt.**
-dontwarn org.openjsse.**
