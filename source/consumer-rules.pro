# Extensions are separate APKs compiled against these classes, so everything they may touch keeps its name.
-keep,allowoptimization class eu.kanade.tachiyomi.** { public protected *; }
-keep,allowoptimization class app.cash.quickjs.** { public protected *; }
-keep,allowoptimization class okhttp3.** { public protected *; }
-keep,allowoptimization class okio.** { public protected *; }
-keep,allowoptimization class org.jsoup.** { public protected *; }
-keep,allowoptimization class rx.** { public protected *; }
-keep,allowoptimization class uy.kohesive.injekt.** { public protected *; }
-keep,allowoptimization class androidx.preference.** { public protected *; }
-keep,allowoptimization class kotlin.** { public protected *; }
-keep,allowoptimization class kotlinx.coroutines.** { public protected *; }
-keep,allowoptimization class kotlinx.serialization.** { public protected *; }
-keepattributes Signature,InnerClasses,EnclosingMethod,*Annotation*
# Injekt resolves types from generic signatures at runtime.
-keep class * extends uy.kohesive.injekt.api.FullTypeReference { *; }
-keep class com.dokar.quickjs.** { *; }
-keepclassmembers class rx.internal.util.unsafe.** { long producerIndex; long consumerIndex; }
-dontwarn rx.internal.util.unsafe.**
-dontwarn org.jspecify.annotations.**
-dontwarn com.google.re2j.**
