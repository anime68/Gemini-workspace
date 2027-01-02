# Donghua Cut Studio v10.0.0 ProGuard / R8 Rules

# FFmpegKit 8.1.9 Full GPL & JNI callbacks
-keep class com.arthenica.ffmpegkit.** { *; }
-keepclassmembers class com.arthenica.ffmpegkit.** { *; }
-dontwarn com.arthenica.ffmpegkit.**

# Preserve data models & enums for JSON import/export and valueOf reflection
-keep class com.donghua.cutstudio.data.model.** { *; }
-keepclassmembers enum com.donghua.cutstudio.data.model.** {
    public static **[] values();
    public static ** valueOf(java.lang.String);
}

# Preserve Foreground Export Service
-keep class com.donghua.cutstudio.service.** { *; }

# Preserve Media3 ExoPlayer, Effect, GL shaders & OpenGL classes
-keep class androidx.media3.** { *; }
-keepclassmembers class androidx.media3.effect.** { *; }
-dontwarn androidx.media3.**
-dontwarn androidx.media3.effect.**

# Preserve Coil image loader internals
-dontwarn coil.**
-dontwarn okhttp3.**
-dontwarn okio.**

# Preserve Kotlin Coroutines & metadata
-keepnames class kotlinx.coroutines.internal.MainDispatcherFactory {}
-keepnames class kotlinx.coroutines.CoroutineExceptionHandler {}
-keepattributes *Annotation*, Signature, InnerClasses, EnclosingMethod

# Remove verbose debug logs in release while keeping errors/warnings
-assumenosideeffects class android.util.Log {
    public static int d(...);
    public static int v(...);
}
