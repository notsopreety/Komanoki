plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.compose.compiler)
    alias(libs.plugins.serialization)
}

android {
    namespace = "eu.kanade.tachiyomi.source"
    compileSdk { version = release(37) { minorApiLevel = 2 } }
    defaultConfig {
        minSdk = 26
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        consumerProguardFiles("consumer-rules.pro")
    }
    compileOptions {
        isCoreLibraryDesugaringEnabled = true
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    coreLibraryDesugaring(libs.desugar)
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.runtime)
    implementation(libs.androidx.core)
    implementation(libs.androidx.webkit)
    implementation(libs.androidx.preference)
    implementation(libs.serialization.okio)
    implementation(libs.okhttp.doh)
    // Extensions are compiled against these too.
    api(libs.okhttp.brotli)
    api(libs.okhttp.zstd)
    implementation(libs.jsoup)
    api(libs.serialization.json)
    api(libs.quickjs)
    api(libs.coroutines.core)
    api(libs.okhttp)
    api(libs.rxjava)
    api(libs.injekt)
    api(libs.logcat)

    androidTestImplementation(libs.test.junit)
    androidTestImplementation(libs.test.runner)
}
