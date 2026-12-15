# Keep enum names: they are stored in the database as text.
-keepclassmembers enum com.smartstudy.ai.domain.model.** { *; }

# kotlinx.serialization (API models)
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.**
-keepclassmembers class com.smartstudy.ai.data.remote.** {
    *** Companion;
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.smartstudy.ai.data.remote.**$$serializer { *; }

# SQLCipher uses JNI
-keep class net.zetetic.database.** { *; }

# PdfBox-Android optional JPEG2000 decoder is not bundled
-dontwarn com.gemalto.jp2.**
-keep class com.tom_roush.pdfbox.** { *; }

# OkHttp optional platforms
-dontwarn org.bouncycastle.**
-dontwarn org.conscrypt.**
-dontwarn org.openjsse.**
