// Shrimpl: makes web apps on the device (docs/SHRIMPL_SPEC.md).
plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.kotlin.compose)
    jacoco
}

/**
 * Puts CHANGELOG.md into the generated assets, for What's new after an update (R14.7), without the items of another
 * [store]: one that ends with `<!-- standard -->` or `<!-- play -->` is for that store's build alone. Releases older than
 * [since], the first one of that store, are left out.
 */
abstract class BundleChangelog : DefaultTask() {
    @get:Input
    abstract val store: Property<String>

    @get:Input
    @get:Optional
    abstract val since: Property<String>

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
        val mark = Regex(" <!-- (standard|play) -->$")
        val blocks = mutableListOf<String>()
        val first = since.orNull?.let(::code)
        val lines = changelog.get().asFile.readLines()
        val older = lines.indexOfFirst { line -> first != null && RELEASE.matchEntire(line)?.let { code(it.groupValues[1]) < first } == true }
        (if (older < 0) lines else lines.take(older)).forEach { line ->
            // An item can go on in indented lines.
            if (line.startsWith("  ") && blocks.isNotEmpty()) blocks += blocks.removeLast() + "\n" + line else blocks += line
        }
        val kept = blocks.filter { block -> mark.find(block)?.let { it.groupValues[1] == store.get() } ?: true }.joinToString("\n") { it.replace(mark, "") }
        check("<!--" !in kept) { "CHANGELOG.md has a comment that isn't a store's mark at the end of an item" }
        out.resolve("CHANGELOG.md").writeText(kept.trimEnd() + "\n")
    }

    /** R11.8: each part of a version after the first is one digit. */
    private fun code(version: String) = version.replace(".", "").toInt()

    private companion object {
        val RELEASE = Regex("""## (\d+\.\d\.\d)""")
    }
}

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

    // R12.8: one app, built for each store. standard (GitHub, Obtainium, F-Droid) adds the APK builder with every
    // install method and Shrimpl's own updates in src/standard; play leaves them out, since Google Play's policy allows
    // no app that installs others or updates itself. Each has an app ID and a signing key of its own, so both fit on one
    // device and neither can replace the other.
    flavorDimensions += "store"
    productFlavors {
        create("standard") { dimension = "store" }
        create("play") {
            dimension = "store"
            applicationId = "com.valghora.shrimpl.play"
        }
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
        val changelog = tasks.register<BundleChangelog>("bundle${variant.name.replaceFirstChar { it.uppercase() }}Changelog") {
            store.set(variant.flavorName)
            if (variant.flavorName == "play") since.set(providers.gradleProperty("shrimpl.playSince"))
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
    // The connection to plugins (docs/SHRIMPL_SPEC.md R17).
    implementation(project(":plugin-api"))
    // The window of a web app, for those that Shrimpl shows itself (docs/SHRIMPL_SPEC.md R16.4).
    implementation(project(":webapp-runtime"))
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
    // The APK builder, with its install permissions and the template, and Shevery installs (R6.1) are in the standard build
    // only (R12.8).
    "standardImplementation"(project(":apk-builder"))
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

apply(from = rootProject.layout.projectDirectory.file("gradle/robolectric.gradle.kts"))

tasks.withType<Test>().configureEach {
    // Coverage of classes Robolectric loads through its own class loader, without the JDK's internals.
    extensions.configure<JacocoTaskExtension> {
        isIncludeNoLocationClasses = true
        excludes = listOf("jdk.internal.*")
    }
}

// The Play build runs only the shared tests that reach what differs with the store, and its own (docs/TESTING.md,
// "Robolectric"). -Pshrimpl.allPlayTests=true runs all it can, as the Android workflow does.
val allPlayTests = providers.gradleProperty("shrimpl.allPlayTests").orNull == "true"
tasks.withType<Test>().matching { it.name.startsWith("testPlay") }.configureEach {
    useJUnit {
        if (!allPlayTests) includeCategories("com.valghora.shrimpl.BothStores")
        excludeCategories("com.valghora.shrimpl.NeedsBuilder")
    }
}
