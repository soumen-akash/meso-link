# Keep youtubedl-android, ffmpeg, Jackson, NewPipeExtractor, OkHttp/Jsoup, and Apache Commons
-keepattributes Signature,InnerClasses,EnclosingMethod,*Annotation*
-keep class com.yausername.youtubedl_android.** { *; }
-keep class com.yausername.youtubedl_common.** { *; }
-keep class com.yausername.ffmpeg.** { *; }
-keep class org.apache.commons.compress.** { *; }
-keep class org.apache.commons.io.** { *; }
-keep class com.fasterxml.jackson.** { *; }
-keep class org.schabi.newpipe.extractor.** { *; }
-keep class org.mozilla.javascript.** { *; }
-keep class org.mozilla.classfile.ClassFileWriter

# Keep domain models & enums serialized with Gson (preserves saved Library across upgrades)
-keep class app.reeldrop.domain.model.** { *; }
-keepclassmembers enum app.reeldrop.domain.model.** { *; }
-keep class com.google.gson.reflect.TypeToken { *; }
-keep class * extends com.google.gson.reflect.TypeToken

# Keep Media3 XML-inflated PlayerView and Android components
-keep class androidx.media3.ui.PlayerView { *; }
-keep class app.reeldrop.ReelDropApp { *; }
-keep class app.reeldrop.MainActivity { *; }
-keep class app.reeldrop.service.DownloadForegroundService { *; }

# Silence harmless optional desktop/reflection warnings from transitive libraries
-dontwarn com.fasterxml.jackson.**
-dontwarn java.awt.**
-dontwarn javax.naming.**
-dontwarn javax.annotation.**
-dontwarn org.apache.commons.io.**
-dontwarn org.apache.commons.compress.**
-dontwarn org.codehaus.mojo.animal_sniffer.**
-dontwarn org.mozilla.javascript.**
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn org.jsoup.**
-dontwarn com.google.protobuf.**
