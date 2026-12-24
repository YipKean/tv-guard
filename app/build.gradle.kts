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
        versionCode = 1
        versionName = "0.1.0"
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

    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
    // The android.jar used by unit tests only has stubs for org.json.
    testImplementation(libs.json)
}
