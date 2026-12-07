plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.eggbert.eggclock"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.eggbert.eggclock"
        minSdk = 31
        targetSdk = 35
        versionCode = (System.getenv("GITHUB_RUN_NUMBER") ?: "1").toInt()
        versionName = "1.5." + (System.getenv("GITHUB_RUN_NUMBER") ?: "0")
    }

    // Release signing comes from environment variables so no key or password lives in the repo.
    // CI sets these from GitHub Actions secrets (see .github/workflows/build.yml).
    // Without them (e.g. a local build), the release APK is built unsigned.
    val releaseKeystore = System.getenv("SIGNING_KEYSTORE_PATH")
    signingConfigs {
        if (!releaseKeystore.isNullOrBlank()) {
            create("release") {
                storeFile = file(releaseKeystore)
                storeType = "pkcs12"
                storePassword = System.getenv("SIGNING_STORE_PASSWORD")
                keyAlias = System.getenv("SIGNING_KEY_ALIAS") ?: "eggclock"
                keyPassword = System.getenv("SIGNING_KEY_PASSWORD")
                // v3 only (minSdk 31): CI then adds the old-to-new key rotation proof with apksigner
                enableV1Signing = false
                enableV2Signing = false
                enableV3Signing = true
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.findByName("release")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}
