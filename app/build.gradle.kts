import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
}

/** What differs from one computer to another stands in local.properties, which git ignores. */
val local = Properties().apply { rootProject.file("local.properties").takeIf(File::exists)?.inputStream()?.use(::load) }
/** The key of the releases, if it is on this computer. */
val signing = Properties().apply { rootProject.file("signing.local.properties").takeIf(File::exists)?.inputStream()?.use(::load) }

android {
    namespace = "app.palmwright"
    compileSdk { version = release(37) { minorApiLevel = 2 } }
    defaultConfig {
        applicationId = "app.palmwright"
        minSdk = 31
        targetSdk = 36
        versionCode = 18
        versionName = "0.11.0"
        // Where a computer may have put Qwen4 for the Dimensity 9500. The app also looks in its own folder. See run/Engine.kt.
        buildConfigField("String", "ENGINE_MODEL", "\"${local.getProperty("palmwright.model", "/data/local/tmp/palmwright/qwen4")}\"")
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }
    flavorDimensions += "cpu"
    productFlavors {
        create("arm64") { dimension = "cpu"; ndk { abiFilters += "arm64-v8a" } }
        create("x64") { dimension = "cpu"; ndk { abiFilters += "x86_64" } }
    }
    signingConfigs {
        if (signing.containsKey("store")) create("release") {
            storeFile = file(signing.getProperty("store")); storePassword = signing.getProperty("password")
            keyAlias = signing.getProperty("alias"); keyPassword = signing.getProperty("password")
        }
    }
    buildTypes {
        release {
            // The same code as in the tests. What R8 would save is nothing beside the server and the Linux system.
            isMinifyEnabled = false
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
        }
    }
    packaging {
        // The server and proot are programs, so Android has to unpack them.
        jniLibs { useLegacyPackaging = true; keepDebugSymbols += "**/*.so" }
        resources.excludes += "/META-INF/{AL2.0,LGPL2.1,LICENSE*,NOTICE*}"
    }
    androidResources { noCompress += "tgz" }
    buildFeatures { compose = true; buildConfig = true }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2026.12.00"))
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.activity:activity-compose:1.13.1")
    implementation("androidx.core:core-ktx:1.20.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.11.1")
    implementation("com.squareup.okhttp3:okhttp:5.5.1")
    implementation("com.squareup.okhttp3:okhttp-sse:5.5.1")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.13.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.11.0")
    implementation("org.commonmark:commonmark:0.33.0")
    implementation("org.commonmark:commonmark-ext-gfm-tables:0.33.0")
    implementation("org.commonmark:commonmark-ext-gfm-strikethrough:0.33.0")
    implementation("org.commonmark:commonmark-ext-autolink:0.33.0")
    implementation("org.commonmark:commonmark-ext-task-list-items:0.33.0")
    implementation("io.github.erweixin:ratex-android:0.1.16")
    implementation("com.github.termux.termux-app:terminal-view:v0.118.3")
    implementation("com.github.termux.termux-app:terminal-emulator:v0.118.3")
    testImplementation("junit:junit:4.13.2")
    androidTestImplementation("androidx.test:runner:1.7.0")
    androidTestImplementation("androidx.test.ext:junit:1.3.0")
    androidTestImplementation("androidx.test.uiautomator:uiautomator:2.3.0")
}
