package com.valghora.shrimpl.plugin

import android.app.PendingIntent
import android.os.Bundle
import android.os.ParcelFileDescriptor
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipException
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

// How what the two sides say looks on the way (docs/SHRIMPL_SPEC.md R17.4). A field that a side doesn't know is ignored; one with the wrong type
// is an error of its own kind and never a crash.

internal const val ABOUT = "about"
internal const val PREPARE = "prepare"
internal const val START = "start"
internal const val PROGRESS = "progress"
internal const val CANCEL = "cancel"
internal const val UNFINISHED = "unfinished"
internal const val ACKNOWLEDGE = "acknowledge"
internal const val OPEN = "open"
internal const val SETTINGS = "settings"
internal const val SET = "set"
internal const val PRESS = "press"
internal const val SAVE = "save"
internal const val READ = "read"

private const val JSON = "json"
private const val ERROR = "error"
private const val DETAIL = "detail"
private const val FILE = "file"
private const val PASSWORD = "password"
private const val INTENTS = "intents"

/** What a call says or is answered with: [json], and what can't be written in it. [intents] by the name the JSON gives each. */
internal class Message(
    val json: JSONObject = JSONObject(),
    val file: ParcelFileDescriptor? = null,
    val password: CharArray? = null,
    val intents: Map<String, PendingIntent> = emptyMap(),
) {
    fun bundle() = Bundle().apply {
        putString(JSON, json.toString())
        file?.let { putParcelable(FILE, it) }
        password?.let { putCharArray(PASSWORD, it) }
        if (intents.isNotEmpty()) putBundle(INTENTS, Bundle().apply { intents.forEach { (name, intent) -> putParcelable(name, intent) } })
    }

    companion object {
        /** Reads [bundle], which another app wrote. */
        fun of(bundle: Bundle?): Message = reading {
            bundle ?: throw PluginException(PluginError.BAD_REQUEST)
            // Only Android's own types are read, never one the other app names.
            bundle.classLoader = null
            bundle.getString(ERROR)?.let { throw PluginException(PluginError.of(it), bundle.getString(DETAIL)) }
            val intents = bundle.getBundle(INTENTS)?.apply { classLoader = null }
            Message(
                JSONObject(bundle.getString(JSON) ?: "{}"),
                bundle.getParcelable(FILE, ParcelFileDescriptor::class.java),
                bundle.getCharArray(PASSWORD),
                intents?.keySet().orEmpty().mapNotNull { name -> intents?.getParcelable(name, PendingIntent::class.java)?.let { name to it } }.toMap(),
            )
        }

        fun failure(e: PluginException) = Bundle().apply {
            putString(ERROR, e.error.code)
            putString(DETAIL, e.detail)
        }
    }
}

/** Turns what goes wrong while reading what the other side wrote, which can be anything, into one error. */
internal fun <T> reading(read: () -> T): T = try {
    read()
} catch (e: JSONException) {
    throw PluginException(PluginError.BAD_REQUEST, e.message, e)
} catch (e: ZipException) {
    throw PluginException(PluginError.BAD_REQUEST, e.message, e)
} catch (e: RuntimeException) {
    throw PluginException(PluginError.BAD_REQUEST, e.message, e)
} catch (e: StackOverflowError) {
    // Reading JSON calls itself for each level.
    throw PluginException(PluginError.BAD_REQUEST, "It is nested too deep.", e)
}

internal fun json(vararg values: Pair<String, Any?>) = JSONObject().apply { values.forEach { (name, value) -> if (value != null) put(name, value) } }

internal fun JSONObject.text(name: String): String? = opt(name) as? String

/** [text] as Shrimpl shows a plugin's words: plain, on one line, of a bounded length, and in the order it was written. */
internal fun shown(text: String) = text.filter { it !in REORDERING }.map { if (it.isISOControl()) ' ' else it }.joinToString("").trim().take(PluginApi.MAX_TEXT)

/** Characters that turn around the text after them, also Shrimpl's own, so that a name could read as another one. */
private const val REORDERING = "\u202A\u202B\u202C\u202D\u202E\u2066\u2067\u2068\u2069"

internal fun JSONArray.texts() = List(length()) { opt(it) }.filterIsInstance<String>()

internal fun JSONArray.objects() = List(length()) { optJSONObject(it) }.filterNotNull()

// ----- The work: a zip with work.json first, then each site's files under the site's place in the list -----

private const val WORK = "work.json"
private const val ICON = "icon"
private const val FILES = "files"

internal fun writeWork(id: String, sites: List<Site>, out: OutputStream) = ZipOutputStream(out).use { zip ->
    fun file(name: String, bytes: ByteArray) {
        zip.putNextEntry(ZipEntry(name))
        zip.write(bytes)
        zip.closeEntry()
    }
    val list = sites.map {
        json(
            "id" to it.id, "action" to it.action.key, "name" to it.name, "address" to it.address, "settings" to JSONObject(it.settings.json()),
            "package" to it.app?.packageName, "version" to it.app?.version,
        )
    }
    file(WORK, json("id" to id, "sites" to JSONArray(list)).toString().toByteArray())
    sites.forEachIndexed { i, site ->
        site.icon?.let {
            file("$i/$ICON/background", it.background)
            file("$i/$ICON/foreground", it.foreground)
            file("$i/$ICON/monochrome", it.monochrome)
            file("$i/$ICON/notification", it.notification)
        }
        site.files.forEach { (name, bytes) -> file("$i/$FILES/$name", bytes) }
    }
}

/** Reads what [writeWork] wrote, keeping to the limits, since it comes from another app: its id and its sites. */
internal fun readWork(from: InputStream): Pair<String, List<Site>> = reading {
    ZipInputStream(from).use { zip ->
        var left = PluginApi.MAX_WORK_BYTES
        fun content(): ByteArray {
            val out = ByteArrayOutputStream()
            val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
            while (true) {
                val read = zip.read(buffer)
                if (read < 0) return out.toByteArray()
                left -= read
                if (left < 0 || out.size() + read > PluginApi.MAX_FILE_BYTES) throw PluginException(PluginError.TOO_LARGE)
                out.write(buffer, 0, read)
            }
        }
        if (zip.nextEntry?.name != WORK) throw PluginException(PluginError.BAD_REQUEST, "The work doesn't begin with $WORK.")
        val work = JSONObject(content().decodeToString())
        val list = work.getJSONArray("sites").objects()
        if (list.size > PluginApi.MAX_SITES) throw PluginException(PluginError.TOO_LARGE)
        val files = List(list.size) { mutableMapOf<String, ByteArray>() }
        generateSequence { zip.nextEntry }.forEach { entry ->
            val (place, rest) = entry.name.split('/', limit = 2).let { it[0].toIntOrNull() to it.getOrNull(1) }
            // A path never leaves the folder it is for.
            if (rest == null || place !in list.indices || rest.split('/').any { it.isEmpty() || it == "." || it == ".." }) {
                throw PluginException(PluginError.BAD_REQUEST, "The work has the file ${entry.name}.")
            }
            files[place!!][rest] = content()
        }
        work.getString("id") to list.mapIndexed { i, site -> site(site, files[i]) }
    }
}

private fun site(site: JSONObject, files: Map<String, ByteArray>): Site {
    val action = site.getString("action")
    fun icon(layer: String) = files["$ICON/$layer"]
    val background = icon("background")
    val foreground = icon("foreground")
    val monochrome = icon("monochrome")
    val notification = icon("notification")
    return Site(
        id = site.getString("id"),
        action = SiteAction.entries.firstOrNull { it.key == action } ?: throw PluginException(PluginError.TOO_NEW, "Unknown action $action."),
        name = site.getString("name"),
        address = site.getString("address"),
        settings = SiteSettings(site.optJSONObject("settings") ?: JSONObject()),
        app = site.text("package")?.let { SiteApp(it, site.getInt("version")) },
        icon = if (background != null && foreground != null && monochrome != null && notification != null) SiteIcon(background, foreground, monochrome, notification) else null,
        files = files.filterKeys { it.startsWith("$FILES/") }.mapKeys { it.key.removePrefix("$FILES/") },
    )
}

// ----- How a site's work goes -----

/** How far the work on one site is: at [step], or ended with [result]. */
data class SiteProgress(val id: String, val step: SiteStep, val result: SiteResult?)

internal fun SiteProgress.json() = json("id" to id, "step" to step.key).also { json ->
    when (val result = result) {
        null -> Unit
        is SiteResult.Done -> json.put("result", "done").put("madeWith", result.madeWith).apply { result.signer?.let { put("signer", it) } }
        SiteResult.Cancelled -> json.put("result", "cancelled")
        SiteResult.NeedsPermission -> json.put("result", "needs-permission")
        SiteResult.Interrupted -> json.put("result", "interrupted")
        is SiteResult.Failed -> json.put("result", "failed").put("why", result.why).put("otherKey", result.otherKey)
    }
}

/** Reads what [json] wrote. A result this side doesn't know is [SiteResult.Interrupted]: nothing is known, so the device has to tell. */
internal fun siteProgress(json: JSONObject) = SiteProgress(
    json.getString("id"),
    SiteStep.of(json.text("step")),
    when (json.text("result")) {
        null -> null
        "done" -> SiteResult.Done(json.text("signer"), json.optInt("madeWith"))
        "cancelled" -> SiteResult.Cancelled
        "needs-permission" -> SiteResult.NeedsPermission
        "failed" -> SiteResult.Failed(shown(json.text("why").orEmpty()), json.optBoolean("otherKey"))
        else -> SiteResult.Interrupted
    },
)

internal fun OpenerInfo.json() = json(
    "makesApps" to makesApps, "settings" to JSONArray(settings.map { it.key }), "localNetwork" to localNetwork, "version" to version, "asks" to asks,
    "signer" to signer, "keyCopied" to keyCopied,
)

internal fun openerInfo(json: JSONObject) = OpenerInfo(
    makesApps = json.getBoolean("makesApps"),
    settings = json.optJSONArray("settings")?.texts().orEmpty().mapNotNullTo(mutableSetOf()) { key -> SiteSetting.entries.firstOrNull { it.key == key } },
    localNetwork = json.optBoolean("localNetwork", true),
    version = json.optInt("version"),
    asks = json.optBoolean("asks", true),
    signer = json.text("signer"),
    keyCopied = json.optBoolean("keyCopied", true),
)

// ----- Settings -----

internal fun settingsMessage(list: List<PluginSetting>): Message {
    val intents = mutableMapOf<String, PendingIntent>()
    val rows = list.map { setting ->
        json(
            "key" to setting.key, "title" to setting.title, "detail" to setting.detail, "enabled" to setting.enabled,
            "section" to setting.section?.let { json("title" to it.title, "icon" to it.icon.key) },
        ).apply {
            when (val kind = setting.kind) {
                is SettingKind.Switch -> put("kind", "switch").put("on", kind.on)
                is SettingKind.Choice -> put("kind", "choice").put("value", kind.value)
                    .put("options", JSONArray(kind.options.map { (value, name) -> json("value" to value, "name" to name) }))
                is SettingKind.Note -> put("kind", "note").putOpt("copy", kind.copy).putOpt("copyLabel", kind.copyLabel)
                is SettingKind.Button -> put("kind", "button").put("label", kind.label).putOpt("question", kind.question?.json())
                is SettingKind.SaveFile -> put("kind", "save-file").put("fileName", kind.fileName).put("type", kind.type).putOpt("password", kind.password?.json())
                is SettingKind.OpenFile -> put("kind", "open-file").put("types", JSONArray(kind.types)).putOpt("password", kind.password?.json())
                is SettingKind.Page -> put("kind", "page").also { intents[setting.key] = kind.opens }
                is SettingKind.Card -> put("kind", "card").putOpt("label", kind.label).putOpt("selects", kind.selects)
            }
        }
    }
    return Message(json("settings" to JSONArray(rows)), intents = intents)
}

internal fun settings(message: Message): List<PluginSetting> = reading {
    message.json.getJSONArray("settings").objects().take(MAX_SETTINGS).mapNotNull { row ->
        val key = row.getString("key")
        val kind = when (row.text("kind")) {
            "switch" -> SettingKind.Switch(row.getBoolean("on"))
            "choice" -> SettingKind.Choice(row.getString("value"), row.getJSONArray("options").objects().map { it.getString("value") to shown(it.getString("name")) })
            "note" -> SettingKind.Note(row.text("copy"), row.text("copyLabel")?.let(::shown))
            "button" -> SettingKind.Button(shown(row.getString("label")), row.optJSONObject("question")?.let(::question))
            "save-file" -> SettingKind.SaveFile(shown(row.getString("fileName")), row.text("type") ?: SettingKind.ANY_FILE, row.optJSONObject("password")?.let(::password))
            "open-file" -> SettingKind.OpenFile(row.getJSONArray("types").texts(), row.optJSONObject("password")?.let(::password))
            "page" -> message.intents[key]?.let(SettingKind::Page)
            "card" -> SettingKind.Card(row.text("label")?.let(::shown), row.text("selects"))
            else -> null
        } ?: return@mapNotNull null
        val section = row.optJSONObject("section")?.let { its ->
            Section(shown(its.getString("title")), SectionIcon.entries.firstOrNull { it.key == its.text("icon") } ?: SectionIcon.GENERAL)
        }
        PluginSetting(key, shown(row.getString("title")), kind, row.text("detail")?.let(::shown), section, row.optBoolean("enabled", true))
    }.distinctBy { it.key }
}

private fun Question.json() = json("title" to title, "text" to text, "action" to action)

private fun question(json: JSONObject) = Question(shown(json.getString("title")), shown(json.getString("text")), shown(json.getString("action")))

private fun Password.json() = json("title" to title, "text" to text, "atLeast" to atLeast)

private fun password(json: JSONObject) = Password(shown(json.getString("title")), shown(json.getString("text")), json.optInt("atLeast", 1).coerceIn(1, MAX_PASSWORD))

internal fun SettingResult.json() = when (this) {
    is SettingResult.Done -> json("result" to "done", "message" to message, "toDo" to toDo)
    is SettingResult.Nothing -> json("result" to "nothing", "message" to message)
    is SettingResult.Failed -> json("result" to "failed", "message" to message)
    is SettingResult.Ask -> json("result" to "ask", "question" to question.json(), "key" to key)
}

internal fun settingResult(message: Message): SettingResult = reading {
    val json = message.json
    when (json.text("result")) {
        "done" -> SettingResult.Done(json.text("message")?.let(::shown), json.optBoolean("toDo"))
        "nothing" -> SettingResult.Nothing(shown(json.getString("message")))
        "failed" -> SettingResult.Failed(shown(json.getString("message")))
        "ask" -> SettingResult.Ask(question(json.getJSONObject("question")), json.getString("key"))
        else -> throw PluginException(PluginError.TOO_NEW, "It answered with a result this side doesn't know.")
    }
}

/** More rows than a page could have; what comes after isn't read. */
private const val MAX_SETTINGS = 200

/** The most characters a plugin can ask a new password to have at least. */
private const val MAX_PASSWORD = 64
