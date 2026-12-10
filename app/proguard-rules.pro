# WordBar Android ProGuard / R8 Rules
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt

# kotlinx.serialization
-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class io.github.wordbar.**$$serializer { *; }
-keepclassmembers class io.github.wordbar.** {
    *** Companion;
}
-keepclasseswithmembers class io.github.wordbar.** {
    kotlinx.serialization.KSerializer serializer(...);
}

# Room entities & databases
-keep class * extends androidx.room.RoomDatabase
-keep @androidx.room.Entity class *
-dontwarn androidx.room.paging.**
