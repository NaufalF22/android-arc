plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
}

// The CI workflow writes the decoded keystore path to this environment variable.
// Use it only when it points to a real file; otherwise use the standard debug key.
val releaseKeystoreFile = providers.environmentVariable("SIGNING_KEYSTORE_PATH")
    .orNull
    ?.takeIf { it.isNotBlank() }
    ?.let { file(it) }
    ?.takeIf { it.isFile }

android {
    namespace = "app.aarc"
    // GeckoView's AndroidX dependencies require API 37.2 (a minor SDK release), which only the block form can express.
    compileSdk {
        version = release(37) {
            minorApiLevel = 2
        }
    }
    defaultConfig {
        applicationId = "app.aarc.android"
        minSdk = 26
        targetSdk = 35
        // CI passes these in (the build number always increases, which is how the in-app updater spots newer builds)
        versionCode = System.getenv("APP_VERSION_CODE")?.toIntOrNull() ?: 1
        versionName = System.getenv("APP_VERSION_NAME") ?: "0.1.0"
        // GeckoView ships big native libs per CPU type: keep only the ones a Googlebook/phone uses
        ndk { abiFilters += listOf("arm64-v8a", "x86_64") }
    }

    signingConfigs {
        if (releaseKeystoreFile != null) {
            create("release") {
                storeFile = releaseKeystoreFile
                storePassword = System.getenv("SIGNING_KEYSTORE_PASSWORD")
                keyAlias = System.getenv("SIGNING_KEY_ALIAS")
                keyPassword = System.getenv("SIGNING_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        getByName("release") {
            // Always produce an installable APK. Configure the four GitHub secrets
            // to use a permanent key that remains compatible across CI builds.
            signingConfig = if (releaseKeystoreFile != null) {
                signingConfigs.getByName("release")
            } else {
                signingConfigs.getByName("debug")
            }
        }
    }

    packaging { jniLibs { useLegacyPackaging = true } }
    buildFeatures { compose = true }
    // Kotlin's jvmTarget follows these options (built-in Kotlin), so there is no kotlinOptions block.
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2026.08.00"))
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation("org.mozilla.geckoview:geckoview:162.0.20261204170453")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.9.0")
}
