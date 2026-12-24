# Keep Kotlinx Serialization models
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt
-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.helium.musicplayer.**$$serializer { *; }
-keepclassmembers class com.helium.musicplayer.** {
    *** Companion;
}
-keepclasseswithmembers class com.helium.musicplayer.** {
    kotlinx.serialization.KSerializer serializer(...);
}
