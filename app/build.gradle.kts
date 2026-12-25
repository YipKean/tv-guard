plugins {
    alias(libs.plugins.android.application)
}

android {
    namespace = "app.tvguard"
    compileSdk = 36
    buildToolsVersion = "36.0.0"

    defaultConfig {
        // Placeholder: choose the real ID before the first public release. It cannot change after that.
        applicationId = "app.tvguard"
        minSdk = 29
        targetSdk = 36
        versionCode = 6
        versionName = "0.5.1"
    }

    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
        }
    }

    // The owner can choose a language the box is not set to, so every language must be installed.
    bundle {
        language {
            enableSplit = false
        }
    }

    buildFeatures {
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    lint {
        warningsAsErrors = true
        // Version updates are a deliberate, separate change.
        disable += listOf("AndroidGradlePluginVersion", "GradleDependency", "NewerVersionAvailable", "OldTargetApi")
    }

    testOptions {
        unitTests.isIncludeAndroidResources = true
    }
}

dependencies {
    implementation(libs.coroutines.android)
    implementation(libs.work.runtime)
    implementation(libs.zxing.core)

    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
    testImplementation(libs.work.testing)
    // The android.jar used by unit tests only has stubs for org.json.
    testImplementation(libs.json)
}
