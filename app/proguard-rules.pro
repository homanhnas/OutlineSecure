# Preserve gomobile Outline engine bindings
-keep class com.outlinesecure.nativeengine.** { *; }
-keep interface com.outlinesecure.nativeengine.** { *; }
-keep class go.** { *; }
-keep interface go.** { *; }

# Preserve kotlinx.serialization models
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt
-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.outlinesecure.data.local.**$$serializer { *; }
-keepclassmembers class com.outlinesecure.data.local.** {
    *** Companion;
}

# Strip verbose debug logs in release builds
-assumenosideeffects class android.util.Log {
    public static int v(...);
    public static int d(...);
    public static int i(...);
}
