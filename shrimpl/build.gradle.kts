// Shrimpl: makes web apps on the device (docs/SHRIMPL_SPEC.md).
plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.kotlin.compose)
    jacoco
}

/** Copies the neutral template release APK and its version into the generated assets (R8.1). */
abstract class BundleTemplate : DefaultTask() {
    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val templateApk: RegularFileProperty

    @get:Input
    abstract val templateVersion: Property<Int>

    @get:OutputDirectory
    abstract val outputDir: DirectoryProperty

    @TaskAction
    fun bundle() {
        val out = outputDir.get().asFile.resolve("template")
        out.deleteRecursively()
        out.mkdirs()
        templateApk.get().asFile.copyTo(out.resolve("template.apk"))
        out.resolve("version").writeText(templateVersion.get().toString())
    }
}

/** Copies CHANGELOG.md into the generated assets, for What's new after an update (R14.7). */
abstract class BundleChangelog : DefaultTask() {
    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val changelog: RegularFileProperty

    @get:OutputDirectory
    abstract val outputDir: DirectoryProperty

    @TaskAction
    fun bundle() {
        val out = outputDir.get().asFile
        out.deleteRecursively()
        out.mkdirs()
        changelog.get().asFile.copyTo(out.resolve("CHANGELOG.md"))
    }
}

val neutralTemplateApk: RegularFile =
    rootProject.layout.projectDirectory.file("template/build/outputs/apk/release/template-release-unsigned.apk")

android {
    namespace = "com.valghora.shrimpl"
    compileSdk {
        version = release(libs.versions.sdkCompile.get().toInt()) { minorApiLevel = libs.versions.sdkCompileMinor.get().toInt() }
    }

    defaultConfig {
        applicationId = "com.valghora.shrimpl"
        minSdk = libs.versions.sdkMin.get().toInt()
        targetSdk = libs.versions.sdkTarget.get().toInt()
        // R11.8: shrimpl.appVersion, as its code; the code only ever rises, so Shrimpl always updates in place.
        versionCode = rootProject.extra["shrimplVersionCode"] as Int
        versionName = providers.gradleProperty("shrimpl.appVersion").get()
        // Instrumented tests run on an emulator in CI (docs/TESTING.md, "The emulator's environment").
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        // R0.2: libraries bring 32-bit copies of their native code, and with one of them in the APK
        // Android would install Shrimpl on a 32-bit device.
        ndk {
            abiFilters += listOf("arm64-v8a", "x86_64")
        }
    }

    // R12.8: one app, built for each store. standard (GitHub, Obtainium, F-Droid) adds Shevery and root
    // installs and Shrimpl's own updates in src/standard; play leaves them out, since Google Play updates
    // Shrimpl and its policy allows no other updater. Both keep one app ID and version, signed with the
    // same key, so either can update the other.
    flavorDimensions += "store"
    productFlavors {
        create("standard") { dimension = "store" }
        create("play") { dimension = "store" }
    }

    // R12.3: the Release workflow passes the release key in these variables. Without them a release
    // build is unsigned, as F-Droid builds it, unless -Pshrimpl.signWithDebugKey=true asks for the
    // debug key (a local test build); it never falls back to a key on its own.
    val releaseKeystore = providers.environmentVariable("SHRIMPL_RELEASE_KEYSTORE").orNull
    val signWithDebugKey = providers.gradleProperty("shrimpl.signWithDebugKey").orNull == "true"
    signingConfigs {
        // R12.3: every machine signs debug builds with this committed key, so a debug build from any
        // session installs over the last one; with each machine's own key, Android refused the update.
        // It is a debug key, which only Shrimpl Debug trusts, never a release.
        getByName("debug") {
            storeFile = file("debug.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
        if (releaseKeystore != null) {
            create("release") {
                storeFile = file(releaseKeystore)
                storePassword = providers.environmentVariable("SHRIMPL_RELEASE_STORE_PASSWORD").get()
                keyAlias = providers.environmentVariable("SHRIMPL_RELEASE_KEY_ALIAS").get()
                keyPassword = providers.environmentVariable("SHRIMPL_RELEASE_KEY_PASSWORD").get()
            }
        }
    }

    val releaseSigning = signingConfigs.findByName("release")
        ?: signingConfigs.getByName("debug").takeIf { signWithDebugKey }

    // R12.3: no dependency metadata in the APK. In an APK it's an encrypted signing block only Google
    // can read, which F-Droid's scanner rejects in the release APK it ships (docs/fdroid/README.md);
    // app bundles keep it for Google Play.
    dependenciesInfo {
        includeInApk = false
    }

    testOptions {
        // Robolectric runs Shrimpl's Compose screens in unit tests (docs/TESTING.md, "Robolectric").
        unitTests.isIncludeAndroidResources = true
    }

    buildFeatures {
        aidl = true // the Shevery shell service (R6.1), in the standard build
        buildConfig = true // the version on the settings page
    }

    buildTypes {
        debug {
            // R12.3: a debug build has its own app ID and name, so it installs beside a release, which
            // it could never update (the keys differ), and the release keeps updating itself (R14).
            applicationIdSuffix = ".debug"
            // Line coverage of the unit and Robolectric tests (testing-setup skill):
            // :shrimpl:createStandardDebugUnitTestCoverageReport writes build/reports/coverage/test/standard/debug.
            enableUnitTestCoverage = true
        }
        release {
            // R8 code and resource optimization with the optimized default rules (r8-analyzer skill,
            // AGP 9.3+ DSL); Shrimpl's own keep rules are in each source set's keepRules folder.
            optimization {
                enable = true
            }
            signingConfig = releaseSigning
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

androidComponents {
    onVariants { variant ->
        val bundle = tasks.register<BundleTemplate>("bundle${variant.name.replaceFirstChar { it.uppercase() }}Template") {
            dependsOn(":template:assembleRelease")
            templateApk.set(neutralTemplateApk)
            templateVersion.set(rootProject.extra["templateVersionCode"] as Int)
        }
        variant.sources.assets?.addGeneratedSourceDirectory(bundle, BundleTemplate::outputDir)
        val changelog = tasks.register<BundleChangelog>("bundle${variant.name.replaceFirstChar { it.uppercase() }}Changelog") {
            changelog.set(rootProject.layout.projectDirectory.file("CHANGELOG.md"))
        }
        variant.sources.assets?.addGeneratedSourceDirectory(changelog, BundleChangelog::outputDir)
    }
}

composeCompiler {
    // :core's immutable models, so the Compose code that takes them can skip (docs/BUILD_NOTES.md,
    // "Compose stability").
    stabilityConfigurationFiles.add(layout.projectDirectory.file("compose-stability.conf"))
    // -Pshrimpl.composeReports=true writes the Compose compiler's stability reports and metrics to
    // build/compose-reports (docs/BUILD_NOTES.md, "Compose stability").
    if (providers.gradleProperty("shrimpl.composeReports").orNull == "true") {
        reportsDestination.set(layout.buildDirectory.dir("compose-reports"))
        metricsDestination.set(layout.buildDirectory.dir("compose-reports"))
    }
}

kotlin {
    jvmToolchain(21)
}

dependencies {
    implementation(project(":core"))
    implementation(project(":core-apk"))
    implementation(libs.androidx.core.ktx)
    // Keeps a pre-release from Shevery's requests out of the standard build (gradle/libs.versions.toml).
    implementation(libs.androidx.annotation)
    implementation(libs.androidx.webkit)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.work.runtime)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material3.adaptive)
    implementation(libs.androidx.compose.material3.adaptive.layout)
    implementation(libs.androidx.compose.material3.adaptive.navigation3)
    // Only for MaterialColors.harmonize, the Harmony badge theme (docs/SHRIMPL_SPEC.md R2.5).
    implementation(libs.material)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.navigation3.runtime)
    implementation(libs.androidx.navigation3.ui)
    implementation(libs.androidx.lifecycle.viewmodel.navigation3)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    // Shevery installs (R6.1) are in the standard build only (R12.8).
    "standardImplementation"(libs.shevery.api)
    "standardImplementation"(libs.shevery.provider)
    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
    testImplementation(platform(libs.androidx.compose.bom))
    testImplementation(libs.androidx.compose.ui.test.junit4)
    testImplementation(libs.androidx.test.espresso.core)
    testImplementation(libs.androidx.test.core)
    testImplementation(libs.androidx.test.runner)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.compose.ui.test.junit4.accessibility)
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.rules)
    androidTestImplementation(libs.androidx.test.core)
    androidTestImplementation(libs.androidx.test.espresso.core)
    androidTestImplementation(libs.androidx.test.uiautomator)
}

// Robolectric's Android runtime comes through Gradle (cached, retried, the same repositories as every
// other dependency) and the tests run Robolectric offline against it, so they never download at test
// time (docs/TESTING.md, "Robolectric").
val robolectricRuntime: Configuration = configurations.create("robolectricRuntime")
dependencies { robolectricRuntime(libs.robolectric.android.all) { isTransitive = false } }
val robolectricRuntimeDir = layout.buildDirectory.dir("robolectric-runtime")
val prepareRobolectricRuntime = tasks.register<Sync>("prepareRobolectricRuntime") {
    from(robolectricRuntime)
    into(robolectricRuntimeDir)
}
tasks.withType<Test>().configureEach {
    dependsOn(prepareRobolectricRuntime)
    systemProperty("robolectric.offline", "true")
    systemProperty("robolectric.dependency.dir", robolectricRuntimeDir.get().asFile.absolutePath)
    // Robolectric reaches into these JDK internals to emulate Android's file descriptors (Java 17+).
    jvmArgs("--add-exports=java.base/jdk.internal.access=ALL-UNNAMED", "--add-opens=java.base/java.io=ALL-UNNAMED")
    // Coverage of classes Robolectric loads through its own class loader, without the JDK's internals.
    extensions.configure<JacocoTaskExtension> {
        isIncludeNoLocationClasses = true
        excludes = listOf("jdk.internal.*")
    }
}
