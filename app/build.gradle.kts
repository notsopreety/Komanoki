import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.compose.compiler)
    alias(libs.plugins.serialization)
    alias(libs.plugins.ksp)
    alias(libs.plugins.baselineprofile)
}

android {
    namespace = "app.komanoki"
    compileSdk { version = release(37) { minorApiLevel = 2 } }

    defaultConfig {
        applicationId = "app.komanoki"
        minSdk = 26
        targetSdk = 36
        versionCode = 5
        versionName = "0.5.0"
        // 32-bit x86 devices are long gone; their copies of the script engine would only cost space.
        ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a", "x86_64") }
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    // Release builds use the key named in local.properties (komanoki.signing=/path/to/signing.properties).
    // Without one they fall back to the debug key, which is fine for trying things out.
    val local = Properties().apply { rootProject.file("local.properties").takeIf { it.exists() }?.inputStream()?.use(::load) }
    // Client ids of trackers that only talk to registered apps. Empty means users enter their own.
    // Source updates are only taken when signed with the private half of this key.
    defaultConfig.buildConfigField("String", "SOURCES_KEY", "\"${providers.gradleProperty("komanoki.sourcesKey").orNull.orEmpty()}\"")
    // The public number of a Discord application. Empty hides the reading status.
    defaultConfig.buildConfigField("String", "DISCORD_ID", "\"${providers.gradleProperty("komanoki.discord").orNull.orEmpty()}\"")
    defaultConfig.buildConfigField("String", "ANILIST_CLIENT", "\"${local.getProperty("komanoki.anilist").orEmpty()}\"")
    defaultConfig.buildConfigField("String", "MAL_CLIENT", "\"${local.getProperty("komanoki.mal").orEmpty()}\"")
    val signing = local.getProperty("komanoki.signing")?.let(::File)?.takeIf { it.exists() }
        ?.let { file -> Properties().apply { file.inputStream().use(::load) } }
    if (signing != null) {
        signingConfigs.create("release") {
            storeFile = File(signing.getProperty("storeFile"))
            storePassword = signing.getProperty("storePassword")
            keyAlias = signing.getProperty("keyAlias")
            keyPassword = signing.getProperty("keyPassword")
        }
    }

    buildTypes {
        debug { applicationIdSuffix = ".debug" }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
        }
    }

    // The database test builds an old version from its recorded shape.
    sourceSets.getByName("androidTest").assets.srcDir("$projectDir/schemas")

    buildFeatures {
        compose = true
        buildConfig = true
        aidl = true
    }

    compileOptions {
        isCoreLibraryDesugaringEnabled = true
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    packaging { resources.excludes += "/META-INF/{AL2.0,LGPL2.1,versions/**}" }
}

kotlin {
    compilerOptions {
        optIn.addAll(
            "androidx.compose.material3.ExperimentalMaterial3Api",
            "androidx.compose.material3.ExperimentalMaterial3ExpressiveApi",
            "androidx.compose.material3.adaptive.ExperimentalMaterial3AdaptiveApi",
            "androidx.compose.animation.ExperimentalSharedTransitionApi",
            "androidx.compose.foundation.layout.ExperimentalLayoutApi",
            "kotlinx.coroutines.ExperimentalCoroutinesApi",
            "kotlinx.coroutines.FlowPreview",
            "org.koitharu.kotatsu.parsers.InternalParsersApi",
            "org.koitharu.kotatsu.parsers.DirectParsersAccess",
        )
    }
}

ksp { arg("room.schemaLocation", "$projectDir/schemas") }

baselineProfile { dexLayoutOptimization = true }

dependencies {
    coreLibraryDesugaring(libs.desugar)
    implementation(project(":source"))
    implementation(libs.serialization.protobuf)
    implementation(libs.androidx.preference)
    implementation(libs.appcompat)
    implementation(libs.glance.appwidget)
    implementation(libs.glance.material3)
    implementation(libs.jsoup)
    "baselineProfile"(project(":baselineprofile"))

    implementation(platform(libs.compose.bom))
    implementation(libs.compose.foundation)
    implementation(libs.compose.animation)
    implementation(libs.compose.material3)
    implementation(libs.compose.navsuite)
    implementation(libs.adaptive)
    implementation(libs.adaptive.layout)
    implementation(libs.adaptive.nav3)
    implementation(libs.nav3.runtime)
    implementation(libs.nav3.ui)
    implementation(libs.lifecycle.runtime)
    implementation(libs.lifecycle.viewmodel)
    implementation(libs.lifecycle.nav3)

    implementation(libs.androidx.core)
    implementation(libs.androidx.activity)
    implementation(libs.androidx.splash)
    implementation(libs.androidx.profileinstaller)
    implementation(libs.coroutines.android)

    implementation(libs.room.runtime)
    implementation(libs.room.ktx)
    ksp(libs.room.compiler)

    implementation(libs.coil.compose)
    implementation(libs.telephoto.coil)
    implementation(libs.materialkolor)
    implementation(libs.androidx.work)
    implementation(libs.serialization.json)
    // Android ships its own org.json.
    implementation(libs.parsers) { exclude(group = "org.json", module = "json") }

    androidTestImplementation(libs.test.junit)
    androidTestImplementation(libs.test.runner)
}
