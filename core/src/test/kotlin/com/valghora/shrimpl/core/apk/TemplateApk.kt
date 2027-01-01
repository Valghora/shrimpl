package com.valghora.shrimpl.core.apk

import java.io.File

/** The real template release APK, built by Gradle before these tests run. */
object TemplateApk {
    val file: File = File(requireNotNull(System.getProperty("templateApk")) { "templateApk not set by Gradle" })
}
