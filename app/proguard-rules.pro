# ParserCatalog looks up "intercept" by name to learn whether a parser alters its images.
-keepclassmembernames class * implements okhttp3.Interceptor { *** intercept(...); }
# The parser library calls jsoup internals.
-keep class org.jsoup.parser.Tag { *; }
-keep class org.jsoup.internal.StringUtil { *; }
-dontwarn org.jspecify.annotations.**
-dontwarn com.google.re2j.**
