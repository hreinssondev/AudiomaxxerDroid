plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
}

android {
    namespace = "com.hreinsson.audiomaxxer"
    compileSdk {
        version = release(37) { minorApiLevel = 2 }
    }
    ndkVersion = "28.2.13676358"

    defaultConfig {
        applicationId = "com.hreinsson.audiomaxxer"
        // Android 10: playback capture (Full engine). DynamicsProcessing (Simple) needs 9.
        minSdk = 29
        targetSdk = 36
        versionCode = 6
        versionName = "0.4.0"
        ndk { abiFilters += listOf("arm64-v8a", "x86_64") }
        externalNativeBuild {
            cmake { cFlags += listOf("-O3", "-ffast-math", "-fno-finite-math-only") }
        }
    }

    signingConfigs {
        // Google Play upload key (./play.sh): kept outside the repo, its password comes from the
        // macOS Keychain. Google re-signs the bundle with the app signing key it keeps.
        create("upload") {
            storeFile = file(System.getenv("AMX_UPLOAD_KEYSTORE")
                ?: "${System.getProperty("user.home")}/.android/audiomaxxer-upload.jks")
            storePassword = System.getenv("AMX_UPLOAD_PASSWORD")
            keyAlias = "upload"
            keyPassword = System.getenv("AMX_UPLOAD_PASSWORD")
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            // GitHub APKs (release.sh) are signed with the debug key so they can be shared and
            // installed directly; -Pplay (play.sh) signs with the Play upload key instead.
            signingConfig = signingConfigs.getByName(
                if (providers.gradleProperty("play").isPresent) "upload" else "debug")
            // Native symbols in the bundle, so Play Console can read native crash reports.
            ndk { debugSymbolLevel = "SYMBOL_TABLE" }
        }
    }

    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = "3.22.1"
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        buildConfig = true  // the version, for connection.log
    }

    testOptions { unitTests.isReturnDefaultValues = true }
}

// Bytecode for Java 17, built by whatever JDK runs Gradle (17+; Android Studio's bundled one works).
kotlin {
    compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) }
}

dependencies {
    val bom = platform("androidx.compose:compose-bom:2026.12.00")
    implementation(bom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-core")
    implementation("androidx.compose.ui:ui-tooling-preview")
    debugImplementation("androidx.compose.ui:ui-tooling")
    implementation("androidx.activity:activity-compose:1.13.0")
    implementation("androidx.core:core-ktx:1.19.1")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.11.1")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.11.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")

    testImplementation("junit:junit:4.13.2")
}
