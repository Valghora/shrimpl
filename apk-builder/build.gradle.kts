// The APK builder (docs/SHRIMPL_SPEC.md R4.1, R4.6): :core-apk on a device, with the signing key, the bundled template
// and the system installer. Shrimpl includes it; it names nothing of Shrimpl's, so a plugin app can hold it too.
plugins {
    alias(libs.plugins.android.library)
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

android {
    namespace = "com.valghora.shrimpl.apkbuilder"
    compileSdk {
        version = release(libs.versions.sdkCompile.get().toInt()) { minorApiLevel = libs.versions.sdkCompileMinor.get().toInt() }
    }

    defaultConfig {
        minSdk = libs.versions.sdkMin.get().toInt()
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

androidComponents {
    onVariants { variant ->
        val bundle = tasks.register<BundleTemplate>("bundle${variant.name.replaceFirstChar { it.uppercase() }}Template") {
            dependsOn(":template:assembleRelease")
            templateApk.set(rootProject.layout.projectDirectory.file("template/build/outputs/apk/release/template-release-unsigned.apk"))
            templateVersion.set(rootProject.extra["templateVersionCode"] as Int)
        }
        variant.sources.assets?.addGeneratedSourceDirectory(bundle, BundleTemplate::outputDir)
    }
}

kotlin {
    jvmToolchain(21)
}

dependencies {
    api(project(":core"))
    api(project(":core-apk"))
    api(project(":plugin-api"))
    api(libs.kotlinx.coroutines.android)
    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.test.core)
}

apply(from = rootProject.layout.projectDirectory.file("gradle/robolectric.gradle.kts"))
