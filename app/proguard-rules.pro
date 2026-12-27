# ==============================================================================
# General ProGuard / R8 Configuration (PillLight)
# ==============================================================================
-keepattributes *Annotation*, InnerClasses, EnclosingMethod, Signature, Exceptions
-keepattributes SourceFile, LineNumberTable
-renamesourcefileattribute SourceFile

# ==============================================================================
# Kotlin & Coroutines
# ==============================================================================
-keepclassmembers class **$WhenMappings {
    <fields>;
}
-keepnames class kotlinx.coroutines.internal.MainDispatcherFactory { *; }
-keepnames class kotlinx.coroutines.CoroutineExceptionHandler { *; }
-keepclassmembernames class kotlinx.coroutines.** {
    volatile <fields>;
}

# ==============================================================================
# Kotlinx Serialization
# ==============================================================================
-dontnote kotlinx.serialization.SerializationKt
-keep @kotlinx.serialization.Serializable class zero.friends.pilllight.** {
    *;
}
-keepclasseswithmembers class zero.friends.pilllight.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep class **$$serializer {
    *;
}
-keepclassmembers class **$$serializer {
    public static **$$serializer INSTANCE;
}

# ==============================================================================
# AndroidX Room & SQLite (KMP)
# ==============================================================================
# libsqliteJni.so JNI FindClass("androidx/sqlite/SQLiteException") & BundledSQLiteDriver
-keep class androidx.sqlite.SQLiteException {
    <init>(...);
}
-keep class androidx.sqlite.driver.bundled.** { *; }

-keep class * extends androidx.room.RoomDatabase {
    <init>(...);
}
-keep @androidx.room.Entity class * {
    <init>(...);
    <fields>;
    <methods>;
}
-keep @androidx.room.Dao interface * {
    <methods>;
}
-keep class * implements androidx.room.RoomDatabase$Callback
-keep class * extends androidx.room.migration.Migration
-keepclassmembers class * {
    @androidx.room.TypeConverter <methods>;
}
-keep class * implements androidx.room.RoomDatabaseConstructor {
    *;
}
-keep class zero.friends.pilllight.data.**_Impl {
    <init>(...);
    public <methods>;
}
-dontwarn androidx.room.paging.**

# ==============================================================================
# Compose Multiplatform Resources & Compottie (Lottie)
# ==============================================================================
-keep class zero.friends.pilllight.core.designsystem.resources.** { *; }
-dontwarn io.github.alexzhirkevich.**
-keep class io.github.alexzhirkevich.compottie.** { *; }

# ==============================================================================
# Coil 3 + Ktor 3 Networking
# ==============================================================================
-dontwarn java.lang.management.**
-dontwarn org.slf4j.**
-dontwarn kotlinx.atomicfu.**
-keep class * implements io.ktor.client.HttpClientEngineContainer { <init>(); }
-keep class * implements coil3.util.FetcherServiceLoaderTarget { <init>(); }

# ==============================================================================
# Domain / Model Enums
# ==============================================================================
-keepclassmembers enum zero.friends.pilllight.core.model.** {
    public static **[] values();
    public static ** valueOf(java.lang.String);
}

# ==============================================================================
# Google Mobile Ads (GMA Next-Gen SDK)
# ==============================================================================
-keep public class com.google.android.libraries.ads.mobile.sdk.** {
    public *;
}

# ==============================================================================
# Google ML Kit Document Scanner (Play Services)
# ==============================================================================
-keep class com.google.mlkit.vision.documentscanner.** { *; }
-keep class com.google.android.gms.internal.mlkit_document_scanner.** { *; }
-dontwarn com.google.mlkit.vision.documentscanner.**
-dontwarn com.google.android.gms.internal.mlkit_document_scanner.**

# ==============================================================================
# Timber
# ==============================================================================
-keep class timber.log.** { *; }
-assumenosideeffects class timber.log.Timber {
    public static void d(...);
    public static void v(...);
    public static void i(...);
}
