plugins { id("com.android.application") }
android {
    namespace = "com.valghora.shrimpl.proto"
    compileSdk { version = release(37) { minorApiLevel = 2 } }
    defaultConfig { applicationId = "com.valghora.shrimpl.proto"; minSdk = 36; targetSdk = 37
        versionCode = (project.findProperty("vc") as String? ?: "1").toInt(); versionName = "0." + versionCode }
}
dependencies { implementation("androidx.webkit:webkit:1.18.0"); implementation("androidx.core:core-ktx:1.19.1") }
