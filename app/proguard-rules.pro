# Rules for release builds (R8). Most libraries ship their own consumer rules; these cover app-specific reflection.

# kotlinx.serialization: keep generated serializers of this app's @Serializable classes.
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.**
-keepclassmembers class com.notetalker.app.** {
    *** Companion;
}
-keepclasseswithmembers class com.notetalker.app.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.notetalker.app.**$$serializer { *; }

# Keep readable stack traces for crash reports.
-keepattributes SourceFile, LineNumberTable
-renamesourcefileattribute SourceFile
