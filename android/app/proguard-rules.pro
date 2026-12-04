# Film Edge Android R8 / ProGuard rules

# Preserve JNI entry points called from libfilmedge_native.so
-keep class io.github.chocoorange27.filmedge.NativeBridge {
    native <methods>;
}
-keepclasseswithmembernames,includedescriptorclasses class * {
    native <methods>;
}

# Preserve kotlinx.serialization models and generated serializers across core, data, and JNI
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt

-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}

-keep,includedescriptorclasses class io.github.chocoorange27.filmedge.**$$serializer { *; }
-keep @kotlinx.serialization.Serializable class io.github.chocoorange27.filmedge.** { *; }
-keepclassmembers enum io.github.chocoorange27.filmedge.** {
    public static **[] values();
    public static ** valueOf(java.lang.String);
    <fields>;
}
-keepclassmembers class io.github.chocoorange27.filmedge.** {
    *** Companion;
}
-keepclasseswithmembers class io.github.chocoorange27.filmedge.** {
    kotlinx.serialization.KSerializer serializer(...);
}

# Preserve AndroidViewModel constructors invoked reflectively by ViewModelProvider
-keepclassmembers class * extends androidx.lifecycle.AndroidViewModel {
    public <init>(android.app.Application);
}
