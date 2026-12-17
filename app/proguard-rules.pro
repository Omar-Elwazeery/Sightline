# Keep Application, Service, and Activity entry points
-keep class com.sightline.app.SightlineApp { *; }
-keep class com.sightline.app.service.** { *; }
-keep class com.sightline.app.MainActivity { *; }

# R8 Full Mode safety: transitive libraries (Room, WorkManager, Firebase Components,
# App Startup) instantiate subclasses reflectively via no-arg constructors.
-keep class * extends androidx.room.RoomDatabase {
    <init>();
}
-keep class * implements com.google.firebase.components.ComponentRegistrar {
    <init>();
}
-keep class * extends androidx.startup.Initializer {
    <init>();
}
-keep class * extends androidx.work.ListenableWorker {
    public <init>(android.content.Context, androidx.work.WorkerParameters);
}
-keep class * extends androidx.work.InputMerger {
    <init>();
}

# ML Kit optional/internal reflection safety
-dontwarn com.google.mlkit.**
-dontwarn com.google.android.gms.**
-keepclassmembers class * {
    @com.google.android.gms.common.annotation.KeepName *;
}

# Google LiteRT JNI reflection safety
-keep class org.tensorflow.lite.** { *; }
-keep class com.google.ai.edge.litert.** { *; }
-dontwarn org.tensorflow.lite.**
-dontwarn com.google.ai.edge.litert.**
