# Full R8 shrinking, optimization, obfuscation, and resource shrinking are enabled for Release APKs.

# Kotlinx Serialization
-keepattributes *Annotation*, InnerClasses, Signature, EnclosingMethod, SourceFile, LineNumberTable
-renamesourcefileattribute SourceFile
-dontnote kotlinx.serialization.AnnotationsKt
-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class cn.coppea.mytool.**$$serializer { *; }
-keepclassmembers class cn.coppea.mytool.** {
    *** Companion;
}
-keepclasseswithmembers class cn.coppea.mytool.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep @kotlinx.serialization.Serializable class cn.coppea.mytool.** { *; }

# Navigation sealed routes (kotlinx.serialization + Mochi typed nav)
-keep class cn.coppea.mytool.core.navigation.AppRoute** { *; }

# OkHttp
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn javax.annotation.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**

# Sora Editor (EventManager looks up Event subclasses by Class; ColorScheme subclasses)
-keep class io.github.rosemoe.sora.event.** { *; }
-keep class * extends io.github.rosemoe.sora.event.Event { *; }
-keep class * extends io.github.rosemoe.sora.widget.schemes.EditorColorScheme { *; }
-dontwarn io.github.rosemoe.sora.**

# Coil & Mochi Compose
-dontwarn coil.**
-dontwarn ui.feice.mochi.**
