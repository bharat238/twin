# Keep enum reflection required by Kotlin/Android runtime
-keepclassmembers enum * { public static **[] values(); public static ** valueOf(java.lang.String); }
-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod,Exceptions

# App entry points & BuildConfig fields
-keep class com.example.TwinApplication { <init>(); }
-keep class com.example.MainActivity { <init>(); }
-keep class com.example.BuildConfig { *; }
-keep class com.example.twin.platform.notifications.TwinFirebaseMessagingService { <init>(); }

# Room entities, DAOs, and generated database implementation
-keep class * extends androidx.room.RoomDatabase { <init>(); }
-keep @androidx.room.Entity class * { <init>(...); }
-keep @androidx.room.Dao class *
-dontwarn androidx.room.paging.**

# WorkManager worker constructor used via reflection
-keep class com.example.twin.platform.notifications.TwinReminderWorker {
    public <init>(android.content.Context, androidx.work.WorkerParameters);
}

# Kotlin Coroutines service-loader names
-keepnames class kotlinx.coroutines.internal.MainDispatcherFactory {}
-keepnames class kotlinx.coroutines.CoroutineExceptionHandler {}
-dontwarn kotlinx.coroutines.flow.**

# Firebase, Play Services, Ads, UMP, Play Games, Billing, Credentials, WorkManager,
# Room, and InstallReferrer ship their own consumer ProGuard rules.
-dontwarn androidx.credentials.**
-dontwarn com.google.errorprone.annotations.**
-dontwarn javax.annotation.**
-dontwarn org.codehaus.mojo.animal_sniffer.**
