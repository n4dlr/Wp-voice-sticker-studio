# Project-specific ProGuard / R8 rules for Voice Sticker Studio

# Keep line numbers for crash diagnostics
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# Room database entities & generated implementations
-keep @androidx.room.Entity class * { *; }
-keep class * extends androidx.room.RoomDatabase { *; }
-dontwarn androidx.room.paging.**

# WhatsApp StickerContentProvider (invoked externally by WhatsApp via reflection/URI)
-keep class com.example.core.whatsapp.StickerContentProvider { *; }

# Home Screen AppWidgetProvider (invoked by system launcher)
-keep class com.example.widget.VoiceStickerWidgetProvider { *; }

# Kotlinx Serialization type-safe navigation routes & models
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt
-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keep,includedescriptorclasses class com.example.**$$serializer { *; }
-keepclassmembers class com.example.** {
    *** Companion;
}
-keepclasseswithmembers class com.example.** {
    kotlinx.serialization.KSerializer serializer(...);
}
