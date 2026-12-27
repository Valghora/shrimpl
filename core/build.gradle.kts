import org.jetbrains.kotlin.gradle.dsl.JvmTarget

// Pure-JVM logic shared by the web app template and Shrimpl (docs/SHRIMPL_SPEC.md R4).
plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.serialization)
    jacoco
}

java {
    // The Android modules compile for Java 17; keep this library's bytecode consumable by them.
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

kotlin {
    jvmToolchain(21)
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

dependencies {
    api(libs.kotlinx.serialization.json)
    testImplementation(libs.junit)
}

// The tests read the real template APK's resource table (docs/SHRIMPL_SPEC.md R7.4), so it is built first.
val templateApk = rootProject.layout.projectDirectory.file("template/build/outputs/apk/release/template-release-unsigned.apk")

tasks.test {
    dependsOn(":template:assembleRelease")
    inputs.file(templateApk).withPropertyName("templateApk")
    systemProperty("templateApk", templateApk.asFile.path)
}

tasks.jacocoTestReport {
    dependsOn(tasks.test)
    reports {
        xml.required.set(true)
        html.required.set(true)
    }
}

tasks.jacocoTestCoverageVerification {
    dependsOn(tasks.test)
    violationRules {
        rule {
            limit {
                counter = "LINE"
                minimum = "0.95".toBigDecimal()
            }
        }
    }
}

tasks.check {
    dependsOn(tasks.jacocoTestCoverageVerification)
}
