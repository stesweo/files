# No reflection in app code.

# The network and archive libraries pick classes by name, so they are kept whole.
-keep class net.schmizz.** { *; }
-keep class com.hierynomus.** { *; }
-keep class com.rapid7.** { *; }
-keep class org.bouncycastle.** { *; }
-keep class com.github.junrar.** { *; }
-keep class net.lingala.zip4j.** { *; }
-keep class org.apache.commons.compress.** { *; }
-keep class org.tukaani.xz.** { *; }
-keep class app.qinfiles.prism.** { *; }
-dontwarn **
