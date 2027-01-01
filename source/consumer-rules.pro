# Extensions are separate APKs compiled against these classes: they call them by name and override their
# methods. So nothing here may be renamed, or optimized (R8 would make methods final that it sees no override of).
# Some extensions even reach private fields of these by reflection.
-keep class eu.kanade.tachiyomi.** { *; }
-keep class app.cash.quickjs.** { public protected *; }
-keep class okhttp3.** { public protected *; }
-keep class okio.** { public protected *; }
-keep class org.jsoup.** { public protected *; }
-keep class rx.** { public protected *; }
-keep class uy.kohesive.injekt.** { public protected *; }
-keep class androidx.preference.** { public protected *; }
-keep class kotlin.** { public protected *; }
-keep class kotlinx.coroutines.** { public protected *; }
-keep class kotlinx.serialization.** { public protected *; }
-keep class com.squareup.zstd.** { public protected *; }
-keepattributes Signature,InnerClasses,EnclosingMethod,*Annotation*
# Injekt resolves types from generic signatures at runtime.
-keep class * extends uy.kohesive.injekt.api.FullTypeReference { *; }
-keep class com.dokar.quickjs.** { *; }
-keepclassmembers class rx.internal.util.unsafe.** { long producerIndex; long consumerIndex; }
-dontwarn rx.internal.util.unsafe.**
-dontwarn org.jspecify.annotations.**
-dontwarn com.google.re2j.**
