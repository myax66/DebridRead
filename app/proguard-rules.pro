# Keep kotlinx.serialization classes
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt
-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class io.github.debridread.**$$serializer { *; }
-keepclassmembers class io.github.debridread.** {
    *** Companion;
}
-keepclasseswithmembers class io.github.debridread.** {
    kotlinx.serialization.KSerializer serializer(...);
}
# Keep Jsoup
-keep class org.jsoup.** { *; }
-dontwarn org.jsoup.**
