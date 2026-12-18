plugins {
    id("com.android.application")
}

android {
    namespace = "io.github.oldmatex.taletally"
    compileSdk = 37

    defaultConfig {
        applicationId = "io.github.oldmatex.taletally"
        minSdk = 28
        targetSdk = 36
        versionCode = 40
        versionName = "0.5.11"
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }

    buildTypes {
        release {
            isMinifyEnabled = false
        }
    }
}

// No library dependencies on purpose: Tale Tally uses only the Android framework,
// so the first build has nothing extra to download or get wrong.
