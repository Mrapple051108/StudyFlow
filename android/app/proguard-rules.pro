# Keep kotlinx-serialization generated serializers & route classes
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt
-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.studyflow.**$$serializer { *; }
-keepclassmembers class com.studyflow.** {
    *** Companion;
}
-keepclasseswithmembers class com.studyflow.** {
    kotlinx.serialization.KSerializer serializer(...);
}

# Keep WebView JS Bridge methods
-keepclassmembers class com.studyflow.app.ui.components.** {
    @android.webkit.JavascriptInterface <methods>;
}
