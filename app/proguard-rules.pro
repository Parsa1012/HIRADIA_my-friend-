# HIRADIA (com.hiradia.academic) — R8 / ProGuard Configuration
# Ensures Release and R8 builds keep all Android components, Room entities/DAOs,
# Firebase AI / App Check registrars, Kotlin Coroutines, and data models intact.

-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod,SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# Manifest-declared Android components
-keep public class com.example.HiradiaApplication { *; }
-keep public class com.example.MainActivity { *; }
-keep public class com.example.service.AnalysisForegroundService { *; }

# Keep HIRADIA domain models, Room entities/DAOs, AI checkpoints, and key pool config
-keep class com.example.model.** { *; }
-keep class com.example.data.** { *; }
-keep class com.example.ai.** { *; }
-keep class com.example.security.** { *; }
-keep class com.example.service.AnalysisLiveStatus { *; }
-keep class com.example.localization.** { *; }

# Keep ViewModel constructors used by Jetpack ViewModelProvider
-keepclassmembers class * extends androidx.lifecycle.ViewModel {
    <init>(...);
}
-keepclassmembers class * extends androidx.lifecycle.AndroidViewModel {
    <init>(...);
}

# Room Database & KSP-generated implementations
-keep class * extends androidx.room.RoomDatabase { *; }
-keep @androidx.room.Entity class * { *; }
-keep @androidx.room.Dao interface * { *; }
-keepclassmembers class * extends androidx.room.RoomDatabase {
    public ** *(...);
}
-dontwarn androidx.room.paging.**

# Firebase Core, AI Logic & App Check
-keep class com.google.firebase.** { *; }
-keepclassmembers class * implements com.google.firebase.components.ComponentRegistrar {
    <init>();
}
-keepclassmembers class * {
    @com.google.firebase.components.Component *;
}
-keepnames class com.google.android.gms.** { *; }
-dontwarn com.google.android.gms.**
-dontwarn com.google.firebase.**

# Kotlin metadata & Coroutines
-keep class kotlin.Metadata { *; }
-keepclassmembers class kotlinx.coroutines.** {
    volatile <fields>;
}
-keepnames class kotlinx.coroutines.internal.MainDispatcherFactory
-keepnames class kotlinx.coroutines.CoroutineExceptionHandler
-dontwarn kotlinx.coroutines.**

# Jetpack DataStore & Coil
-keep class androidx.datastore.** { *; }
-keep class coil.** { *; }
-dontwarn coil.**

# Suppress harmless warnings for optional desktop/JDK APIs referenced by libraries
-dontwarn java.lang.invoke.StringConcatFactory
-dontwarn org.codehaus.mojo.animal_sniffer.IgnoreJRERequirement
-dontwarn javax.annotation.**
