import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

val appVersion = rootProject.file("../pubspec.yaml").readLines()
    .single { it.startsWith("version:") }.substringAfter(":").trim().split("+")

android {
    namespace = "com.stdeel.core"
    compileSdk { version = release(36) { minorApiLevel = 1 } }
    defaultConfig {
        applicationId = "com.stdeel.steel"
        minSdk = 26
        targetSdk = 36
        versionCode = appVersion.last().toInt()
        versionName = appVersion.first()
    }
    signingConfigs.getByName("debug") {
        enableV1Signing = false
        enableV2Signing = true
        enableV3Signing = false
        enableV4Signing = false
    }
    signingConfigs.create("production") {
        val dir = rootProject.file("../android")
        val props = Properties()
        dir.resolve("key.properties").takeIf { it.isFile }?.inputStream()?.use { props.load(it) }
        storeFile = dir.resolve(props.getProperty("storeFile", "upload-keystore.jks"))
        storePassword = props.getProperty("storePassword")
        keyAlias = props.getProperty("keyAlias")
        keyPassword = props.getProperty("keyPassword")
        enableV1Signing = false
        enableV2Signing = true
        enableV3Signing = false
        enableV4Signing = false
    }
    buildTypes {
        debug { applicationIdSuffix = ".dev" }
        release {
            signingConfig = signingConfigs.getByName("production")
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
        }
    }
    buildTypes.create("qa") {
        initWith(buildTypes.getByName("release"))
        applicationIdSuffix = ".qa"
        matchingFallbacks += "release"
        signingConfig = signingConfigs.getByName("debug")
    }
    sourceSets["main"].res.srcDir("../../android/app/src/main/res")
    buildFeatures { compose = true; buildConfig = true }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
dependencies {
    implementation(project(":shared"))
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.9.0")
    implementation("androidx.activity:activity-compose:1.12.4")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.10.0")
    implementation("androidx.compose.material3:material3:1.4.0")
    implementation("androidx.exifinterface:exifinterface:1.4.2")
}
