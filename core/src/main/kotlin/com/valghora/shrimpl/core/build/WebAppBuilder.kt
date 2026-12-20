package com.valghora.shrimpl.core.build

import com.android.apksig.ApkSigner
import com.android.apksig.ApkVerifier
import com.android.apksig.KeyConfig
import com.valghora.shrimpl.core.Versions
import com.valghora.shrimpl.core.profile.Profile
import com.valghora.shrimpl.core.profile.ProfileCodec
import com.valghora.shrimpl.core.profile.ProfileValidator
import java.io.File
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

/** Replacement launcher and notification icon layers, as PNG bytes (docs/SHRIMPL_SPEC.md R10.3). */
class IconSet(
    val background: ByteArray,
    val foreground: ByteArray,
    val monochrome: ByteArray,
    val notification: ByteArray,
)

/**
 * What to build: a profile, its build number, optionally its icons (null keeps the template's), and
 * [extras]: more entries under `assets/shrimpl/` by path, such as the embedded record (R11.6).
 */
data class WebAppSpec(
    val profile: Profile,
    val buildNumber: Int,
    val icons: IconSet? = null,
    val extras: Map<String, ByteArray> = emptyMap(),
) {
    val packageName: String get() = WebAppBuilder.packageNameFor(profile.appId)
}

/** The built APK and what it was checked to contain. */
data class BuiltWebApp(
    val apk: File,
    val packageName: String,
    val versionCode: Int,
    val versionName: String,
    val signerFingerprint: String,
)

/**
 * The web app can't be built: invalid settings, a template without an
 * expected entry, or a failed signature or manifest check.
 */
class BuildException(message: String, cause: Throwable? = null) : Exception(message, cause)

/** The build was cancelled before it finished; the partial output is deleted. */
class BuildCancelledException : Exception("Build cancelled")

/**
 * Builds a web app on the device from the template APK (docs/SHRIMPL_SPEC.md R8): patches the
 * manifest, replaces the profile and the icons at their fixed paths (R7.4) and keeps every other entry
 * (R8.3), signs with Shrimpl's key, and verifies the signature, package and label (R8.4).
 */
object WebAppBuilder {
    const val PACKAGE_PREFIX = "com.valghora.shrimpl.app"
    const val TEMPLATE_PACKAGE = "com.valghora.shrimpl.template"

    /** Fixed paths inside the template APK (R7.4); resource files have none, see [Icons]. */
    object Paths {
        const val MANIFEST = "AndroidManifest.xml"
        const val PROFILE = "assets/shrimpl/profile.json"
        const val RESOURCES = "resources.arsc"
        val REQUIRED = listOf(MANIFEST, PROFILE, RESOURCES)
    }

    /**
     * The template's icon drawables, by resource name (R7.4): the adaptive icon's layers and the
     * notification icon, PNG placeholders the builder replaces. The release build shortens their file
     * paths, so [iconFiles] finds them through the resource table.
     */
    object Icons {
        const val BACKGROUND = "ic_launcher_background"
        const val FOREGROUND = "ic_launcher_foreground"
        const val MONOCHROME = "ic_launcher_monochrome"
        const val NOTIFICATION = "ic_stat_notify"
        val ALL = setOf(BACKGROUND, FOREGROUND, MONOCHROME, NOTIFICATION)
    }

    /**
     * The files of [apk]'s [Icons], by resource name, as its resource table names them (R7.4): a
     * template's, a built web app's (it keeps the template's table) or an installed one's. Throws
     * [BuildException] when the APK has no readable table.
     */
    fun iconFiles(apk: ZipFile): Map<String, List<String>> {
        val entry = apk.getEntry(Paths.RESOURCES) ?: throw BuildException("The APK has no resource table")
        return try {
            ResourceTable.files(apk.getInputStream(entry).use { it.readBytes() }, "drawable", Icons.ALL)
        } catch (e: ResourceTableException) {
            throw BuildException("The APK's resource table can't be read: ${e.message}")
        }
    }

    enum class Stage { PATCHING, SIGNING, VERIFYING }

    private const val FOREGROUND_SERVICE = "android.permission.FOREGROUND_SERVICE"
    private const val FOREGROUND_SERVICE_SPECIAL_USE = "android.permission.FOREGROUND_SERVICE_SPECIAL_USE"
    private const val FOREGROUND_SERVICE_MICROPHONE = "android.permission.FOREGROUND_SERVICE_MICROPHONE"
    private const val FOREGROUND_SERVICE_CAMERA = "android.permission.FOREGROUND_SERVICE_CAMERA"

    private const val EXTRAS_DIRECTORY = "assets/shrimpl/"
    private val V1_SIGNATURE = Regex("""META-INF/(MANIFEST\.MF|[^/]+\.(SF|RSA|DSA|EC))""")
    private val PACKAGE_NAME = Regex("""[a-z][a-z0-9_]*(\.[a-z][a-z0-9_]*)+""")

    /** The installed package name for [appId] (R8.2). */
    fun packageNameFor(appId: String) = "$PACKAGE_PREFIX.$appId"

    /**
     * Permissions and features to remove for capabilities the profile does not enable (R7.3). Stay
     * connected's service (T8.5) keeps its foreground permissions only when on, and its microphone and
     * camera types only with those permissions.
     */
    fun removals(profile: Profile): Pair<Set<String>, Set<String>> {
        val permissions = mutableSetOf<String>()
        val features = mutableSetOf<String>()
        if (!profile.stayConnected) permissions += setOf(FOREGROUND_SERVICE, FOREGROUND_SERVICE_SPECIAL_USE)
        if (!profile.allowMicrophone) {
            permissions += setOf("android.permission.RECORD_AUDIO", "android.permission.MODIFY_AUDIO_SETTINGS")
            features += "android.hardware.microphone"
        }
        if (!profile.allowMicrophone || !profile.stayConnected) permissions += FOREGROUND_SERVICE_MICROPHONE
        if (!profile.allowCamera) {
            permissions += "android.permission.CAMERA"
            features += setOf("android.hardware.camera", "android.hardware.camera.autofocus")
        }
        if (!profile.allowCamera || !profile.stayConnected) permissions += FOREGROUND_SERVICE_CAMERA
        if (!profile.allowNotifications) permissions += "android.permission.POST_NOTIFICATIONS"
        if (!profile.allowLocation) {
            permissions += setOf("android.permission.ACCESS_FINE_LOCATION", "android.permission.ACCESS_COARSE_LOCATION")
            features += setOf("android.hardware.location", "android.hardware.location.gps")
        }
        return permissions to features
    }

    /** Reads the versionCode from [template]'s manifest (R11.4, R11.8); throws [BuildException] when the manifest or the attribute is missing. */
    fun templateVersion(template: File): Int = ZipFile(template).use { zip ->
        val entry = zip.getEntry(Paths.MANIFEST) ?: throw BuildException("The template has no manifest")
        ManifestPatcher.read(zip.getInputStream(entry).use { it.readBytes() }).versionCode
            ?: throw BuildException("The template manifest has no versionCode")
    }

    /**
     * Builds [spec] from [template] into [output], signed with [key], reporting
     * each [Stage]. Throws [BuildException] for invalid settings or a failed
     * check, and [BuildCancelledException] when [isCancelled] turns true.
     */
    fun build(
        template: File,
        output: File,
        spec: WebAppSpec,
        key: SigningKey,
        onStage: (Stage) -> Unit = {},
        isCancelled: () -> Boolean = { false },
    ): BuiltWebApp {
        val errors = ProfileValidator.validate(spec.profile)
        if (errors.isNotEmpty()) {
            throw BuildException("Invalid settings: " + errors.joinToString("; ") { "${it.field}: ${it.message}" })
        }
        if (spec.buildNumber < 1) throw BuildException("Build number must be at least 1")
        spec.extras.keys.firstOrNull { !it.startsWith(EXTRAS_DIRECTORY) || it in Paths.REQUIRED || ".." in it }?.let {
            throw BuildException("Invalid extra entry $it")
        }
        val packageName = spec.packageName
        if (!PACKAGE_NAME.matches(packageName)) throw BuildException("Invalid package name $packageName")

        fun checkCancelled() {
            if (isCancelled()) throw BuildCancelledException()
        }

        val unsigned = File(output.parentFile, output.name + ".unsigned")
        try {
            onStage(Stage.PATCHING)
            val templateVersion = templateVersion(template)
            val versionName = Versions.webAppVersionName(templateVersion, spec.buildNumber)
            val (permissions, features) = removals(spec.profile)
            val edits = ManifestEdits(
                packageName = packageName,
                label = spec.profile.name,
                versionCode = spec.buildNumber,
                versionName = versionName,
                removePermissions = permissions,
                removeFeatures = features,
                launchMode = if (spec.profile.enableMultiWindow) LaunchMode.SINGLE_INSTANCE_PER_TASK else LaunchMode.SINGLE_TASK,
                window = with(spec.profile) {
                    WindowLayout(defaultWindowDp.width, defaultWindowDp.height, minWindowDp.width, minWindowDp.height)
                },
                multiInstance = spec.profile.enableMultiWindow,
            )
            val icons = spec.icons?.let {
                mapOf(
                    Icons.BACKGROUND to it.background,
                    Icons.FOREGROUND to it.foreground,
                    Icons.MONOCHROME to it.monochrome,
                    Icons.NOTIFICATION to it.notification,
                )
            }.orEmpty()
            val replacements = mapOf(Paths.PROFILE to ProfileCodec.encode(spec.profile).toByteArray(Charsets.UTF_8))
            rewrite(template, unsigned, edits, replacements, icons, spec.extras)
            checkCancelled()

            onStage(Stage.SIGNING)
            val signer = ApkSigner.SignerConfig.Builder("shrimpl", KeyConfig.Jca(key.privateKey), listOf(key.certificate)).build()
            ApkSigner.Builder(listOf(signer))
                .setInputApk(unsigned)
                .setOutputApk(output)
                .setV1SigningEnabled(false)
                .setV2SigningEnabled(true)
                .setV3SigningEnabled(true)
                .setAlignmentPreserved(false) // re-align stored entries (resources.arsc must be 4-byte aligned)
                .build()
                .sign()
            checkCancelled()

            onStage(Stage.VERIFYING)
            verify(output, key, edits)
            return BuiltWebApp(output, packageName, spec.buildNumber, versionName, key.fingerprint)
        } catch (e: BuildCancelledException) {
            output.delete()
            throw e
        } finally {
            unsigned.delete()
        }
    }

    /**
     * Copies the template with the patched manifest and replaced entries, keeping each entry's
     * compression, then adds [extras] (replacing any the template already has). [icons] go by
     * resource name, to whichever files the template's resource table names for them.
     */
    private fun rewrite(
        template: File,
        out: File,
        edits: ManifestEdits,
        paths: Map<String, ByteArray>,
        icons: Map<String, ByteArray>,
        extras: Map<String, ByteArray>,
    ) {
        ZipFile(template).use { zip ->
            val missing = Paths.REQUIRED.filter { zip.getEntry(it) == null }
            if (missing.isNotEmpty()) throw BuildException("The template is missing ${missing.joinToString()}")
            if (templatePackage(zip) != TEMPLATE_PACKAGE) {
                throw BuildException("Not the Shrimpl template (package ${templatePackage(zip)})")
            }
            val replacements = paths + iconReplacements(zip, icons)
            ZipOutputStream(out.outputStream().buffered()).use { zipOut ->
                for (entry in zip.entries()) {
                    if (V1_SIGNATURE.matches(entry.name) || entry.name in extras) continue
                    val data = when (entry.name) {
                        Paths.MANIFEST -> ManifestPatcher.patch(zip.getInputStream(entry).use { it.readBytes() }, edits)
                        in replacements -> replacements.getValue(entry.name)
                        else -> zip.getInputStream(entry).use { it.readBytes() }
                    }
                    zipOut.putNextEntry(copyOf(entry, data))
                    zipOut.write(data)
                    zipOut.closeEntry()
                }
                extras.forEach { (name, data) ->
                    zipOut.putNextEntry(ZipEntry(name).apply { method = ZipEntry.DEFLATED })
                    zipOut.write(data)
                    zipOut.closeEntry()
                }
            }
        }
    }

    /** Each of [icons] at every file the template names for it; one it doesn't have stops the build. */
    private fun iconReplacements(zip: ZipFile, icons: Map<String, ByteArray>): Map<String, ByteArray> {
        if (icons.isEmpty()) return emptyMap()
        val files = iconFiles(zip)
        return icons.flatMap { (name, data) ->
            val paths = files[name].orEmpty().filter { zip.getEntry(it) != null }
            if (paths.isEmpty()) throw BuildException("The template has no $name icon")
            paths.map { it to data }
        }.toMap()
    }

    private fun templatePackage(zip: ZipFile): String =
        ManifestPatcher.read(zip.getInputStream(zip.getEntry(Paths.MANIFEST)).use { it.readBytes() }).packageName

    private fun copyOf(entry: ZipEntry, data: ByteArray) = ZipEntry(entry.name).apply {
        time = entry.time
        if (entry.method == ZipEntry.STORED) {
            method = ZipEntry.STORED
            size = data.size.toLong()
            compressedSize = data.size.toLong()
            crc = CRC32().apply { update(data) }.value
        } else {
            method = ZipEntry.DEFLATED
        }
    }

    /** The signature verifies with our certificate (R8.4), and the manifest says what we asked for. */
    private fun verify(apk: File, key: SigningKey, edits: ManifestEdits) {
        val result = ApkVerifier.Builder(apk).build().verify()
        if (!result.isVerified) throw BuildException("Signature check failed: ${result.errors.joinToString()}")
        if (result.signerCertificates.firstOrNull() != key.certificate) throw BuildException("Signed with an unexpected key")
        val info = ZipFile(apk).use { zip ->
            ManifestPatcher.read(zip.getInputStream(zip.getEntry(Paths.MANIFEST)).use { it.readBytes() })
        }
        val problems = buildList {
            if (info.packageName != edits.packageName) add("package is ${info.packageName}")
            if (info.literalLabel != edits.label) add("label is ${info.literalLabel}")
            if (info.versionCode != edits.versionCode) add("versionCode is ${info.versionCode}")
            if (info.permissions.any { it in edits.removePermissions }) add("a removed permission is still declared")
        }
        if (problems.isNotEmpty()) throw BuildException("The built APK is not as intended: ${problems.joinToString()}")
    }
}
