# Keep rules for zAudio. Add one with a reason per entry.

# kotlinx.serialization
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt
-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.jsquared.zaudio.**$$serializer { *; }
-keepclassmembers class com.jsquared.zaudio.** {
    *** Companion;
}
-keepclasseswithmembers class com.jsquared.zaudio.** {
    kotlinx.serialization.KSerializer serializer(...);
}

# OkHttp
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**

# Media3: session services are instantiated from the manifest.
-keep class * extends androidx.media3.session.MediaSessionService { *; }

# LiteRT-LM is called from native code by name.
-keep class com.google.ai.edge.litertlm.** { *; }
