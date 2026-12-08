# No reflection, no native code.
# commons-compress references optional compression libraries that are not bundled (this app only uses TAR).
-dontwarn org.tukaani.xz.**
-dontwarn com.github.luben.zstd.**
-dontwarn org.brotli.dec.**
-dontwarn org.objectweb.asm.**
-dontwarn javax.annotation.**
-dontwarn java.lang.invoke.**
# The mpv JNI layer looks up this object and its event callbacks by their JVM names.
-keep class is.xyz.mpv.MPVLib { *; }
-keep class com.nejuni.lsd.MpvPlayerActivity { *; }
-keep class com.nejuni.lsd.IRootFs** { *; }
-keep class com.nejuni.lsd.RootFsBinder { *; }
-keep class com.nejuni.lsd.LibSuFsService { *; }
-keep class com.nejuni.lsd.LibSuShellInitializer { *; }
-keep class com.nejuni.lsd.ShizukuFsService { *; }
-keep class rikka.shizuku.** { *; }
-keep class com.topjohnwu.superuser.** { *; }
-dontwarn rikka.shizuku.**
