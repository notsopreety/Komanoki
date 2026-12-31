# Injekt resolves types from generic signatures at runtime.
-keepattributes Signature,InnerClasses,EnclosingMethod
-keep class * extends uy.kohesive.injekt.api.FullTypeReference { *; }
# R8 full mode drops a subclass's generic signature unless the parent is kept too.
-keep class uy.kohesive.injekt.api.FullTypeReference { *; }
-keep interface uy.kohesive.injekt.api.TypeReference { *; }
-keep,allowobfuscation class eu.kanade.tachiyomi.network.NetworkHelper
-keep,allowobfuscation class eu.kanade.tachiyomi.network.interceptor.RequestRateLimitPolicy
-dontwarn rx.internal.util.unsafe.**
-keepclassmembers class rx.internal.util.unsafe.** { long producerIndex; long consumerIndex; }
-dontwarn org.jspecify.annotations.**
-dontwarn com.google.re2j.**
