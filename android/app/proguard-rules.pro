# Keep kotlinx.serialization generated serializers for Aura Notes wire models
-keepattributes *Annotation*, InnerClasses, Signature
-dontnote kotlinx.serialization.AnnotationsKt
-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.auranotes.android.core.model.**$$serializer { *; }
-keep,includedescriptorclasses class com.auranotes.android.feature.sync.**$$serializer { *; }
-keepclassmembers class com.auranotes.android.core.model.** {
    *** Companion;
}
-keepclassmembers class com.auranotes.android.feature.sync.** {
    *** Companion;
}
-keep enum com.auranotes.android.core.model.** { *; }
-keep enum com.auranotes.android.feature.sync.** { *; }

# Room, OkHttp & Jsoup
-keep class * extends androidx.room.RoomDatabase
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn org.jsoup.**
