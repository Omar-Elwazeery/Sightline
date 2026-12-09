# Keep Service and Activity entry points
-keep class com.sightline.app.service.** { *; }
-keep class com.sightline.app.MainActivity { *; }

# ML Kit optional/internal reflection safety
-dontwarn com.google.mlkit.**
-dontwarn com.google.android.gms.**
-keepclassmembers class * {
    @com.google.android.gms.common.annotation.KeepName *;
}
