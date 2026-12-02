# Add project specific ProGuard rules here.
# By default, the flags in this file are appended to flags specified
# in /home/iwo/android-sdk/tools/proguard/proguard-android.txt
# You can edit the include path and order by changing the proguardFiles
# directive in build.gradle.
#
# For more details, see
#   http://developer.android.com/guide/developing/tools/proguard.html

# Add any project specific keep options here:

# Keep all class members with native methods (crucial for JNI linking)
-keepclasseswithmembernames class * {
    native <methods>;
}

# Keep all classes and interfaces in the main packages from being renamed or stripped
-keep class org.dslul.openboard.inputmethod.** { *; }
-keep interface org.dslul.openboard.inputmethod.** { *; }
-keep enum org.dslul.openboard.inputmethod.** { *; }

# ============================================================
# GOOGLE ML KIT — TRANSLATE
# R8/ProGuard must NOT touch any ML Kit class.
# These rules prevent stripping of reflection-based model loading,
# JNI bridges, and internal GMS service calls used by Translate API.
# ============================================================

# Core ML Kit Translate API
-keep class com.google.mlkit.** { *; }
-keepnames class com.google.mlkit.** { *; }
-keepclassmembers class com.google.mlkit.** { *; }

# GMS Internal ML Kit Translate runtime (loaded reflectively)
-keep class com.google.android.gms.internal.mlkit_translate.** { *; }
-keepnames class com.google.android.gms.internal.mlkit_translate.** { *; }
-keepclassmembers class com.google.android.gms.internal.mlkit_translate.** { *; }

# GMS ML Kit Common (RemoteModelManager, DownloadConditions, etc.)
-keep class com.google.android.gms.internal.mlkit_common.** { *; }
-keep class com.google.android.gms.internal.mlkit_language_id.** { *; }

# Google Tasks API used by ML Kit callbacks (addOnSuccessListener, etc.)
-keep class com.google.android.gms.tasks.** { *; }
-keepclassmembers class com.google.android.gms.tasks.** { *; }

# Google Play Core / Model Delivery (used by RemoteModelManager)
-keep class com.google.android.play.core.** { *; }

# Kotlin lambdas used as ML Kit callbacks — must NOT be obfuscated
-keep class kotlin.jvm.functions.Function* { *; }
-keepclassmembers class * implements kotlin.jvm.functions.Function* { *; }
