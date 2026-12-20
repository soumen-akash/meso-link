# Keep youtubedl-android, ffmpeg, and Jackson JSON mapping models
-keepattributes Signature,InnerClasses,EnclosingMethod,*Annotation*
-keep class com.yausername.youtubedl_android.** { *; }
-keep class com.yausername.youtubedl_common.** { *; }
-keep class com.yausername.ffmpeg.** { *; }
-keep class com.fasterxml.jackson.** { *; }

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
-dontwarn org.apache.commons.io.**
-dontwarn org.codehaus.mojo.animal_sniffer.**
