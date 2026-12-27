-keep public class * extends android.app.Activity
-keep public class * extends android.app.Application
-keep public class * extends android.app.Service
-keep public class * extends android.content.BroadcastReceiver
-keep public class * extends android.content.ContentProvider
-keep public class * extends android.app.backup.BackupAgentHelper
-keep public class * extends android.preference.Preference

-keepattributes SourceFile,LineNumberTable
-keepattributes *Annotation*, Signature, EnclosingMethod

-keep class kotlin.Metadata { *; }
-dontwarn kotlin.internal.PlatformImplementationsKt

-keep class * extends androidx.room.RoomDatabase
-keep @androidx.room.Entity class *
-keepclassmembers class * {
  @androidx.room.* <fields>;
  @androidx.room.* <methods>;
}
-dontwarn androidx.room.paging.**

-keepclassmembers class * {
    @kotlinx.serialization.Serializable <fields>;
}
-keepclassmembers class * {
    @kotlinx.serialization.SerialName <fields>;
}

-keep class io.ktor.server.netty.** { *; }
-keep class io.ktor.serialization.** { *; }
-keepnames class io.ktor.**

-keep class io.netty.** { *; }
-keep class io.ktor.server.netty.** { *; }
-dontwarn io.ktor.**
-dontwarn okhttp3.internal.platform.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**

-keep class com.auth0.jwt.** { *; }
-keep class com.auth0.jwt.impl.** { *; }
-keep class com.auth0.jwt.interfaces.** { *; }
-keep class com.fasterxml.jackson.** { *; }
-keepclassmembers class * {
    @com.fasterxml.jackson.annotation.* *;
}
-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod
-dontwarn com.auth0.**
-dontwarn com.fasterxml.jackson.**

-assumenosideeffects class android.util.Log {
    public static int v(...);
    public static int d(...);
    public static int i(...);
    public static int w(...);
    public static int e(...);
}

-dontwarn com.google.j2objc.annotations.**
-dontwarn io.netty.internal.tcnative.**
-dontwarn org.apache.log4j.**
-dontwarn org.apache.logging.log4j.**
-dontwarn org.eclipse.jetty.npn.**
-dontwarn reactor.blockhound.**

-dontwarn com.aayushatharva.brotli4j.**
-dontwarn com.github.luben.zstd.**
-dontwarn com.google.protobuf.**
-dontwarn com.jcraft.jzlib.**
-dontwarn com.ning.compress.**
-dontwarn com.oracle.svm.core.annotate.**
-dontwarn lzma.sdk.**
-dontwarn net.jpountz.lz4.**
-dontwarn net.jpountz.xxhash.**
-dontwarn org.jboss.marshalling.**
-dontwarn sun.security.x509.**

-dontwarn io.ktor.**
-dontwarn okio.**
-dontwarn org.slf4j.**

-keep class com.google.zxing.** { *; }
-keep class com.journeyapps.barcodescanner.** { *; }

-dontwarn androidx.test.**
-dontwarn org.junit.**
-dontwarn com.google.devtools.ksp.**

-optimizations !code/simplification/arithmetic,!field/*,!class/merging/*

-keep class net.zetetic.database.** { *; }
-dontwarn net.zetetic.database.**

-dontwarn java.awt.**
-dontwarn javax.naming.**
-dontwarn javax.xml.stream.**
-dontwarn jdk.jfr.**
-dontwarn net.sf.saxon.**
-dontwarn org.osgi.annotation.bundle.**
-dontwarn org.apache.batik.**

-keepattributes RuntimeVisibleAnnotations,RuntimeInvisibleAnnotations,InnerClasses
-keep class com.openapps.fintrack.cert.** { *; }
-keep @interface com.openapps.fintrack.cert.asn1.Asn1Class { *; }
-keep @interface com.openapps.fintrack.cert.asn1.Asn1Field { *; }
-keepclassmembers enum com.openapps.fintrack.cert.** { *; }

-dontwarn io.netty.**
-dontwarn com.fasterxml.jackson.**
-dontwarn com.auth0.jwt.**
-dontwarn java.beans.**
-dontwarn java.lang.management.**
-dontwarn javax.lang.model.**
-dontwarn javax.annotation.**
-dontwarn javax.enterprise.**
-dontwarn javax.servlet.**
-dontwarn org.w3c.dom.bootstrap.**
-dontwarn org.apache.commons.logging.**
-dontwarn org.codehaus.mojo.animal_sniffer.**
-dontwarn com.sun.**
-dontwarn sun.misc.**
-dontwarn sun.security.**
-dontwarn org.graalvm.**

-keepclasseswithmembernames,includedescriptorclasses class * {
    native <methods>;
}
-keep class com.openapps.fintrack.ai.llm.LlamaNative { *; }
-keep interface com.openapps.fintrack.ai.llm.NativeTextListener { *; }
-keepclassmembers class * implements com.openapps.fintrack.ai.llm.NativeTextListener {
    boolean onText(byte[]);
}
