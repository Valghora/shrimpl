// The window of a web app (docs/TEMPLATE_SPEC.md T1.4): what the template and any other app that shows sites share. It
// names no app of its own and declares no activity, as Shrimpl's patcher changes the first one in the template (R7.1).
plugins {
    alias(libs.plugins.android.library)
}

android {
    // Fixed for every web app, as the template's (docs/SHRIMPL_SPEC.md R7.6).
    namespace = "com.valghora.shrimpl.runtime"
    // Shrimpl has resources of its own; without a prefix, one of the same name would take the other's place.
    resourcePrefix = "site_"
    compileSdk {
        version = release(libs.versions.sdkCompile.get().toInt()) { minorApiLevel = libs.versions.sdkCompileMinor.get().toInt() }
    }

    defaultConfig {
        minSdk = libs.versions.sdkMin.get().toInt()
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    testOptions {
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
    api(project(":core"))
    api(libs.androidx.core.ktx)
    api(libs.androidx.appcompat)
    api(libs.material)
    api(libs.androidx.activity.ktx)
    api(libs.androidx.webkit)
    implementation(libs.androidx.swiperefreshlayout)
    testImplementation(libs.junit)
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.rules)
}
