plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "app.mlbblimiter"
    compileSdk = 34

    defaultConfig {
        applicationId = "app.mlbblimiter"
        minSdk = 30
        targetSdk = 34
        // versionCode: GitHub's run number, which only goes up, so every release installs as an
        // update. versionName: the release tag without its "v" (tag v1.5 -> 1.5), set by the workflow.
        versionCode = (System.getenv("GITHUB_RUN_NUMBER") ?: "1").toInt()
        versionName = System.getenv("VERSION_NAME") ?: "dev"

        // Both phones are 64-bit ARM. Leaving out ML Kit's OCR engine for the other CPU types
        // makes the APK several MB smaller.
        ndk {
            abiFilters += "arm64-v8a"
        }
    }

    // A fixed key, so every build is signed the same and installs as an update over the last one.
    // The key file is NOT in git (the repo is public): the workflow writes it here from the
    // APK_KEYSTORE secret for each build and deletes it afterwards.
    signingConfigs {
        getByName("debug") {
            storeFile = file("debug.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
    }

    buildTypes {
        // The release build is what gets published: not debuggable, a bit smaller and faster.
        // Signed with the same fixed key, so it installs over the debug builds too.
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("debug")
        }
    }

    // Lint isn't part of this project's checks; don't let it stop a release build.
    lint {
        checkReleaseBuilds = false
        abortOnError = false
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
}

dependencies {
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("com.google.android.material:material:1.12.0")

    // On-device OCR, model is bundled in the APK (no download needed at runtime)
    implementation("com.google.mlkit:text-recognition:16.0.0")
}
