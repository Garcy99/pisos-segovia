# kotlinx.serialization
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.**
-keepclassmembers class kotlinx.serialization.json.** { *** Companion; }
-keep,includedescriptorclasses class com.garcy.pisossegovia.**$$serializer { *; }
-keepclassmembers class com.garcy.pisossegovia.** { *** Companion; }
-keepclasseswithmembers class com.garcy.pisossegovia.** { kotlinx.serialization.KSerializer serializer(...); }
# osmdroid
-dontwarn org.osmdroid.**
-dontwarn okhttp3.**
-dontwarn okio.**
