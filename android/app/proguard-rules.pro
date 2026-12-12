# Factory Audit — R8 / ProGuard Release Rules

# Keep Room entities, DAOs, and generated database classes
-keep class com.factoryaudit.data.local.entity.** { *; }
-keep class com.factoryaudit.data.local.dao.** { *; }
-keep class * extends androidx.room.RoomDatabase
-keep @androidx.room.Entity class *
-dontwarn androidx.room.paging.**

# Keep Hilt / Dagger generated components and ViewModel constructors
-keep class dagger.hilt.** { *; }
-keep class javax.inject.** { *; }
-keep class * extends androidx.lifecycle.ViewModel {
    <init>(...);
}

# Keep Paging 3 runtime classes
-keep class androidx.paging.** { *; }

# Keep AndroidX Security Crypto & Tink primitives for EncryptedSharedPreferences
-keep class androidx.security.crypto.** { *; }
-keep class com.google.crypto.tink.** { *; }
-dontwarn com.google.crypto.tink.**

# Preserve Kotlin coroutines & metadata needed for reflection/serialization
-keepattributes *Annotation*, Signature, InnerClasses, EnclosingMethod
-keepnames class kotlinx.coroutines.internal.MainDispatcherFactory {}
-keepnames class kotlinx.coroutines.CoroutineExceptionHandler {}
-keepclassmembers class kotlinx.coroutines.** {
    volatile <fields>;
}

# Strip verbose debug logging in release builds
-assumenosideeffects class android.util.Log {
    public static boolean isLoggable(java.lang.String, int);
    public static int v(...);
    public static int d(...);
    public static int i(...);
}
