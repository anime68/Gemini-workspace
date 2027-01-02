# Donghua Cut Studio ProGuard / R8 Rules (v7.0.0)
-keep class com.arthenica.ffmpegkit.** { *; }
-dontwarn com.arthenica.ffmpegkit.**

# Preserve data models & enums for JSON import/export and reflection
-keep class com.donghua.cutstudio.data.model.** { *; }
-keepclassmembers enum com.donghua.cutstudio.data.model.** {
    public static **[] values();
    public static ** valueOf(java.lang.String);
}

# Preserve Media3 ExoPlayer & OpenGL classes
-keep class androidx.media3.** { *; }
-dontwarn androidx.media3.**

# Preserve Coroutines
-keepnames class kotlinx.coroutines.internal.MainDispatcherFactory {}
-keepnames class kotlinx.coroutines.CoroutineExceptionHandler {}
