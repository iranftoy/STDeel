plugins {
    id("org.jetbrains.kotlin.multiplatform")
    id("com.android.kotlin.multiplatform.library")
    id("org.jetbrains.compose")
    id("org.jetbrains.kotlin.plugin.compose")
}

kotlin {
    jvmToolchain(17)
    android {
        namespace = "com.stdeel.core.shared"
        compileSdk { version = release(37) { minorApiLevel = 0 } }
        minSdk = 26
    }
    jvm()
    sourceSets {
        commonMain.dependencies {
            implementation("top.yukonga.miuix.kmp:miuix-blur:0.9.4")
            implementation("io.github.zusrsoft:latex-renderer:1.5.4")
            implementation("io.github.zusrsoft:latex-parser:1.5.4")
            implementation("io.github.zusrsoft:latex-base:1.5.4")
            implementation("org.jetbrains.compose.material3:material3:1.9.0")
            implementation("org.jetbrains.compose.material:material-icons-core:1.7.3")
            implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.10.2")
            implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.9.0")
            implementation("com.squareup.okio:okio:3.16.2")
            implementation("io.ktor:ktor-client-core:3.3.3")
        }
        androidMain { kotlin.srcDir("src/jvmShared/kotlin") }
        jvmMain { kotlin.srcDir("src/jvmShared/kotlin") }
        androidMain.dependencies { implementation("io.ktor:ktor-client-okhttp:3.3.3") }
        jvmMain.dependencies {
            implementation("io.ktor:ktor-client-okhttp:3.3.3")
            implementation(compose.desktop.currentOs)
            implementation("org.apache.pdfbox:pdfbox:3.0.5")
            implementation("org.xerial:sqlite-jdbc:3.50.3.0")
            implementation("org.jetbrains.kotlinx:kotlinx-coroutines-swing:1.10.2")
        }
        commonTest.dependencies {
            implementation(kotlin("test"))
            implementation("io.ktor:ktor-client-mock:3.3.3")
        }
    }
}

val pubspec = rootProject.file("../pubspec.yaml")
val appVersion = pubspec.readLines().single { it.startsWith("version:") }.substringAfter(":").trim().substringBefore("+")
tasks.named<ProcessResources>("jvmProcessResources") {
    from(pubspec) {
        rename { "stdeel-version.txt" }
        filter { line: String -> if (line.startsWith("version:")) appVersion else "" }
    }
}
compose.desktop {
    application {
        mainClass = "com.stdeel.core.DesktopKt"
        nativeDistributions {
            packageName = "STDeel"
            packageVersion = appVersion
            modules("java.sql", "jdk.unsupported", "jdk.crypto.ec", "java.naming")
        }
    }
}
