# Preserve line numbers and file names for readable crash stack traces.
-keepattributes SourceFile,LineNumberTable

# Keep Kotlinx Serialization backup models and generated serializers.
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt
-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.zuraruldev.mikusongstracker.data.backup.**$$serializer { *; }
-keepclassmembers class com.zuraruldev.mikusongstracker.data.backup.** {
    *** Companion;
}
-keepclasseswithmembers class com.zuraruldev.mikusongstracker.data.backup.** {
    kotlinx.serialization.KSerializer serializer(...);
}

# Keep Room entities and projection data classes used by DAO queries.
-keep class com.zuraruldev.mikusongstracker.data.db.** { *; }

# Keep WorkManager worker constructor invoked via reflection.
-keep class com.zuraruldev.mikusongstracker.tracking.TrackingWatchdogWorker {
    public <init>(android.content.Context, androidx.work.WorkerParameters);
}
