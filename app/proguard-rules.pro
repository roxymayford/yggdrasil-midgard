# RoxTerm R8 / ProGuard Rules

# Keep SSHJ and its dynamic SPI / crypto providers
-keep class net.schmizz.sshj.** { *; }
-keep class com.hierynomus.** { *; }
-keep class net.i2p.crypto.eddsa.** { *; }
-keep class org.bouncycastle.** { *; }

# Keep Google Tink crypto primitives and protobuf lite models
-keep class com.google.crypto.tink.** { *; }

# Keep Chaquopy Python runtime, JNI bridge classes, and Midgard kernel emitter callback
-keep class com.chaquo.python.** { *; }
-keepclassmembers class com.chaquo.python.** {
    native <methods>;
}
-keep class com.roxymayford.roxterm.midgard.kernel.KernelEventEmitter { *; }

# Optional desktop/JVM packages referenced by sshj, EdDSA & BouncyCastle
-dontwarn javax.naming.**
-dontwarn java.lang.management.**
-dontwarn org.ietf.jgss.**
-dontwarn com.jcraft.jzlib.**
-dontwarn org.bouncycastle.**
-dontwarn java.awt.**
-dontwarn javax.security.auth.**
-dontwarn sun.security.x509.**

# Strip verbose and debug logs in release builds
-assumenosideeffects class android.util.Log {
    public static boolean isLoggable(java.lang.String, int);
    public static int v(...);
    public static int d(...);
}
