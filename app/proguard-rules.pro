# Release (R8) keep rules for Vibe Coding.
# Consumer rules from Firebase, Room, Moshi and Retrofit cover most of
# their own internals; the rules below cover app-level reflection.

# Crash reports must stay readable: keep line numbers, hide source names.
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# Shizuku binder API is reached reflectively.
-keep class rikka.shizuku.** { *; }
-keep interface rikka.shizuku.** { *; }

# kotlinx.serialization: generated serializers are looked up reflectively.
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.**
-keepclassmembers class **$$serializer { *; }
-keepclasseswithmembers class ** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.example.**$$serializer { *; }
-keepclassmembers class com.example.** {
    *** Companion;
}
-keepclasseswithmembers class com.example.** {
    kotlinx.serialization.KSerializer serializer(...);
}

# Moshi codegen adapters are referenced by generated code; keep model
# classes and their adapters so JSON mapping survives obfuscation.
-keep class com.example.domain.model.** { *; }
-keep class **JsonAdapter { *; }
-keepnames @com.squareup.moshi.JsonClass class *

# Room entities/DAOs (also covered by Room consumer rules; belt and braces).
-keep class com.example.data.local.** { *; }

# Firebase / Firestore model mapping uses reflection on getters/setters.
-keepclassmembers class com.example.** {
    public <init>();
    public * get*();
    public void set*(***);
}
-keepattributes Signature, Exceptions

# Retrofit service interfaces: keep generic signatures for converters.
-keep,allowobfuscation,allowshrinking interface retrofit2.Call
-keep,allowobfuscation,allowshrinking class retrofit2.Response
-keepattributes RuntimeVisibleAnnotations, RuntimeVisibleParameterAnnotations
