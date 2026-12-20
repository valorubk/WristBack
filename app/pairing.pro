# Do not emit peer metadata from the ADB transport, in release builds.
-assumenosideeffects class android.util.Log {
    public static int d(...);
    public static int v(...);
}
-keep class org.conscrypt.OpenSSLProvider { *; }
-keep class org.conscrypt.Conscrypt { *; }
-keep class **.spake2.** { *; }
-dontwarn org.conscrypt.**
-dontwarn javax.naming.**
-dontwarn java.lang.management.**
-dontwarn java.beans.**
-dontwarn java.awt.**
-dontwarn javax.security.auth.kerberos.**
-dontwarn java.security.cert.CertPathValidator$**
-maximumremovedandroidloglevel 3
