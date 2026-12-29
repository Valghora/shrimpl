// What a plugin app and Shrimpl share (docs/SHRIMPL_SPEC.md R17): the types, the connection and its rules. It has nothing of
// Shrimpl's in it, neither :core nor Compose, so that a plugin's author needs only this.
plugins {
    alias(libs.plugins.android.library)
}

android {
    namespace = "com.valghora.shrimpl.plugin"
    resourcePrefix = "shrimpl_plugin_"
    compileSdk {
        version = release(libs.versions.sdkCompile.get().toInt()) { minorApiLevel = libs.versions.sdkCompileMinor.get().toInt() }
    }

    defaultConfig {
        minSdk = libs.versions.sdkMin.get().toInt()
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    buildFeatures {
        aidl = true
    }

    testOptions {
        // Robolectric (docs/TESTING.md, "Robolectric").
        unitTests.isIncludeAndroidResources = true
        targetSdk = libs.versions.sdkTarget.get().toInt()
    }

    lint {
        targetSdk = libs.versions.sdkTarget.get().toInt()
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

kotlin {
    jvmToolchain(21)
}

dependencies {
    api(libs.kotlinx.coroutines.android)
    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.test.core)
    // Signs the app that a test checks; the library itself uses nothing of ours.
    testImplementation(project(":core-apk"))
    testImplementation(libs.apksig)
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.androidx.test.runner)
}

apply(from = rootProject.layout.projectDirectory.file("gradle/robolectric.gradle.kts"))
