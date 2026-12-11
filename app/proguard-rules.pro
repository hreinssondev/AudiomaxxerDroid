# JNI entry points
-keepclasseswithmembernames class * { native <methods>; }
# kotlinx.serialization
-keepattributes *Annotation*, InnerClasses
-keepclassmembers class com.hreinsson.audiomaxxer.** { *** Companion; }
-keepclasseswithmembers class com.hreinsson.audiomaxxer.** { kotlinx.serialization.KSerializer serializer(...); }
