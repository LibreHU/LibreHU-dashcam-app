import java.io.ByteArrayOutputStream

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.compose.compiler)
}

fun git(vararg args: String): String? =
    try {
        val out = ByteArrayOutputStream()
        val p = ProcessBuilder("git", *args).directory(rootDir).redirectErrorStream(true).start()
        p.inputStream.copyTo(out)
        if (p.waitFor() == 0) out.toString().trim() else null
    } catch (_: Exception) {
        null
    }

fun branchName(): String = System.getenv("GITHUB_REF_NAME")?.takeIf { it.isNotBlank() } ?: git("rev-parse", "--abbrev-ref", "HEAD") ?: "local"

// Signing: the NEW LibreHU key for new apps (2026, alias librehu-apps), given by the CI from its secrets. Without
// them (a fork, a local build) the release APK is signed with the debug key and the CI does not publish it.
val releaseKeystore = System.getenv("LIBREHU_KEYSTORE")?.takeIf { it.isNotBlank() }?.let { file(it) }

android {
    namespace = "org.librehu.dashcam"
    compileSdk = 37

    defaultConfig {
        applicationId = "org.librehu.dashcam"
        minSdk = 28
        targetSdk = 35
        versionCode = git("rev-list", "--count", "HEAD")?.toIntOrNull() ?: 1
        versionName = (git("describe", "--tags", "--always", "--dirty", "--exclude", "latest-*", "--exclude", "build-*") ?: "dev") + "-" + branchName()

        ndk {
            abiFilters += listOf("arm64-v8a", "armeabi-v7a")
        }

        // Size: keep only the 20 languages of the app (the 18 of Open Headunit + fr + en). AndroidX / Material
        // bring ~80 more that would stay in the APK otherwise.
        resourceConfigurations.addAll(
            listOf(
                "en", "fr", "cs", "es", "hi", "in", "it", "ka", "ko", "nl", "pt-rBR", "pt-rPT", "ro", "ru", "th", "tr",
                "uk", "vi", "zh-rCN", "zh-rTW",
            ),
        )
    }

    // Size: no dependency metadata block in the APK (only Google Play reads it; LibreHU apps ship by OTA).
    dependenciesInfo {
        includeInApk = false
        includeInBundle = false
    }

    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
        }
    }

    signingConfigs {
        if (releaseKeystore != null) {
            create("librehuApps") {
                storeFile = releaseKeystore
                storePassword = System.getenv("LIBREHU_KEYSTORE_PASSWORD")
                keyAlias = System.getenv("LIBREHU_KEY_ALIAS") ?: "librehu-apps"
                keyPassword = System.getenv("LIBREHU_KEY_PASSWORD") ?: System.getenv("LIBREHU_KEYSTORE_PASSWORD")
            }
        }
    }

    buildTypes {
        getByName("release") {
            signingConfig = if (releaseKeystore != null) signingConfigs.getByName("librehuApps") else signingConfigs.getByName("debug")
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    lint {
        checkReleaseBuilds = false
        disable += setOf("ProtectedPermissions", "OldTargetApi")
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

dependencies {
    val composeBom = platform(libs.compose.bom)
    implementation(composeBom)
    implementation(libs.compose.ui)
    implementation(libs.compose.material3)
    implementation(libs.compose.material.icons)
    implementation(libs.core.ktx)
    implementation(libs.activity.compose)
    implementation(libs.lifecycle.runtime.compose)
    implementation(libs.coroutines.android)
    implementation(libs.media3.exoplayer)
    testImplementation(libs.junit)
}
