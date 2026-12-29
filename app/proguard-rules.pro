# These are reached from native code or picked by name, so they are kept whole.
-keep class com.artifex.mupdf.** { *; }
-keep class com.termux.** { *; }
-keep class com.github.junrar.** { *; }
-keep class net.lingala.zip4j.** { *; }
-keep class org.apache.commons.compress.** { *; }
-keep class org.tukaani.xz.** { *; }
-keepclassmembers class * { @android.webkit.JavascriptInterface <methods>; }
-dontwarn **
