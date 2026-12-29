# Keep Kotlin / Serialization metadata needed at runtime
-keepattributes *Annotation*, InnerClasses, EnclosingMethod, Signature
-dontnote kotlinx.serialization.AnnotationsKt

# kotlinx.serialization: keep @Serializable classes, generated $$serializer, and Companion.serializer()
-keep,includedescriptorclasses class com.cloudy.player.data.netease.** { *; }
-keep,includedescriptorclasses class com.cloudy.player.data.multi.** { *; }
-keep,includedescriptorclasses class com.cloudy.player.data.qq.** { *; }
-keep,includedescriptorclasses class com.cloudy.player.data.bilibili.** { *; }
-keep,includedescriptorclasses class com.cloudy.player.ui.visual.BackdropMode { *; }
-keep,includedescriptorclasses class com.cloudy.player.ui.visual.BackdropMode$** { *; }

-keepclassmembers class * {
    @kotlinx.serialization.SerialName <fields>;
}

-keepclassmembers class **$Companion {
    *** serializer(...);
}

-keepclasseswithmembers class * {
    public static *** serializer(...);
}

-keepclassmembers enum com.cloudy.player.** {
    public static **[] values();
    public static ** valueOf(java.lang.String);
}

# Keep WebView @JavascriptInterface callbacks in Release builds (QQ security & Bilibili Geetest)
-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}
