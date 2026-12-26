plugins { id("com.android.application") }
android {
    namespace = "com.valghora.shrimpl.proto.plugin"
    compileSdk { version = release(37) { minorApiLevel = 2 } }
    defaultConfig { applicationId = "com.valghora.shrimpl.proto.plugin"; minSdk = 36; targetSdk = 37
        versionCode = (project.findProperty("vc") as String? ?: "1").toInt(); versionName = "0." + versionCode }
}
dependencies {  }
