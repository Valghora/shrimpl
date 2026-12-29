package com.valghora.shrimpl.plugin

import android.app.PendingIntent
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.util.Log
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

/**
 * [text] as Shrimpl shows a plugin's words: plain, on one line, of a bounded length, and in the order it was written. Characters that can't be seen are left
 * out, also those that turn around the text after them, but for the two joiners that some scripts and emoji need.
 */
internal fun shown(text: String): String = buildString {
    text.codePoints().forEach { char ->
        when (Character.getType(char).toByte()) {
            Character.CONTROL, Character.LINE_SEPARATOR, Character.PARAGRAPH_SEPARATOR -> append(' ')
            Character.FORMAT -> if (char == NON_JOINER || char == JOINER) appendCodePoint(char)
            else -> appendCodePoint(char)
        }
    }
}.trim().take(PluginApi.MAX_TEXT)

/** [text] as [shown], but for the blank lines between its first [MAX_PARAGRAPHS] paragraphs. */
internal fun shownParagraphs(text: String): String =
    text.split("\n\n").map(::shown).filter(String::isNotEmpty).take(MAX_PARAGRAPHS).joinToString("\n\n").take(PluginApi.MAX_TEXT)

private const val MAX_PARAGRAPHS = 4

/** The name [label] of the app [packageName] as Shrimpl shows a plugin's: on one line, short enough for a title, and its package when nothing of it can be seen. */
fun shownName(label: String, packageName: String): String {
    val name = shown(label)
    if (name.codePoints().allMatch { it in BLANK || Character.isWhitespace(it) || Character.getType(it).toByte() == Character.FORMAT }) return packageName
    return if (name.length <= PluginApi.MAX_NAME) name else name.take(PluginApi.MAX_NAME).trimEnd { it.isHighSurrogate() || it.isWhitespace() } + "\u2026"
}

private const val NON_JOINER = 0x200C
private const val JOINER = 0x200D

/** Letters and symbols without a shape: the Hangul fillers and the empty Braille cell. */
private val BLANK = setOf(0x115F, 0x1160, 0x3164, 0xFFA0, 0x2800)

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
            "package" to it.app.packageName, "version" to it.app.version,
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
        app = SiteApp(site.getString("package"), site.getInt("version")),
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
        is SiteResult.Done -> json.put("result", "done").putOpt("madeWith", result.madeWith)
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
        "done" -> SiteResult.Done(if (json.has("madeWith")) json.getInt("madeWith") else null)
        "cancelled" -> SiteResult.Cancelled
        "needs-permission" -> SiteResult.NeedsPermission
        "failed" -> SiteResult.Failed(shown(json.text("why").orEmpty()), json.optBoolean("otherKey"))
        else -> SiteResult.Interrupted
    },
)

internal fun PluginInfo.json() = json(Ability.MAKE_APPS.key to maker?.json())

internal fun pluginInfo(json: JSONObject) = PluginInfo(json.optJSONObject(Ability.MAKE_APPS.key)?.let(::makerInfo))

internal fun MakerInfo.json() = json(
    "settings" to JSONArray(settings.map { it.key }), "version" to version, "signer" to signer, "keyCopied" to keyCopied, "keyUnreadable" to keyUnreadable,
    "localNetwork" to localNetwork, "asks" to asks,
)

internal fun makerInfo(json: JSONObject) = MakerInfo(
    settings = json.optJSONArray("settings")?.texts().orEmpty().mapNotNullTo(mutableSetOf()) { key -> SiteSetting.entries.firstOrNull { it.key == key } },
    version = json.getInt("version"),
    signer = json.text("signer"),
    keyCopied = json.optBoolean("keyCopied", true),
    keyUnreadable = json.optBoolean("keyUnreadable"),
    localNetwork = json.optBoolean("localNetwork", true),
    asks = json.optBoolean("asks", true),
)

// ----- Settings -----

internal fun settingsMessage(list: List<PluginSetting>): Message {
    checkRows(list)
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

/** Throws for a row that Shrimpl couldn't show, with a text for the plugin's author, who meets it in the first test. */
private fun checkRows(list: List<PluginSetting>) {
    val keys = mutableSetOf<String>()
    list.forEach { row ->
        fun check(right: Boolean, what: String) = require(right) { "The setting \"${row.key}\" $what." }
        check(row.key.isNotBlank(), "(\"${row.title}\") has no key")
        check(keys.add(row.key), "is there twice: each needs a key of its own")
        check(row.title.isNotBlank(), "has no title")
        when (val kind = row.kind) {
            is SettingKind.Choice -> check(kind.options.any { it.first == kind.value }, "has the value \"${kind.value}\", which isn't one of its options")
            is SettingKind.Page -> check(kind.opens.isActivity, "opens something that is no activity")
            is SettingKind.Card -> {
                check((kind.label == null) == (kind.selects == null), "needs both a label and what it selects, or neither")
                val selected = list.firstOrNull { it.key == kind.selects }?.kind
                check(
                    kind.selects == null || selected is SettingKind.Button || selected is SettingKind.SaveFile || selected is SettingKind.OpenFile || selected is SettingKind.Page,
                    "selects \"${kind.selects}\", which is no button, file or page on it",
                )
            }
            else -> Unit
        }
    }
}

/** The rows in [message]. One that can't be read is left out, and the log says which. */
internal fun settings(message: Message): List<PluginSetting> = reading {
    message.json.getJSONArray("settings").objects().take(MAX_SETTINGS).mapNotNull { row ->
        try {
            setting(row, message.intents)
        } catch (e: JSONException) {
            Log.w(PluginApi.TAG, "The setting \"${row.text("key")}\" is left out: ${e.message}")
            null
        }
    }.distinctBy { it.key }
}

private fun setting(row: JSONObject, intents: Map<String, PendingIntent>): PluginSetting? {
    val key = row.getString("key")
    val kind = when (row.text("kind")) {
        "switch" -> SettingKind.Switch(row.getBoolean("on"))
        "choice" -> SettingKind.Choice(row.getString("value"), row.getJSONArray("options").objects().map { it.getString("value") to shown(it.getString("name")) })
        "note" -> SettingKind.Note(row.text("copy"), row.text("copyLabel")?.let(::shown))
        "button" -> SettingKind.Button(shown(row.getString("label")), row.optJSONObject("question")?.let(::question))
        "save-file" -> SettingKind.SaveFile(shown(row.getString("fileName")), row.text("type") ?: SettingKind.ANY_FILE, row.optJSONObject("password")?.let(::password))
        "open-file" -> SettingKind.OpenFile(row.getJSONArray("types").texts(), row.optJSONObject("password")?.let(::password))
        "page" -> intents[key]?.let(SettingKind::Page)
        "card" -> SettingKind.Card(row.text("label")?.let(::shown), row.text("selects"))
        else -> null
    } ?: return null
    val section = row.optJSONObject("section")?.let { its ->
        Section(shown(its.getString("title")), SectionIcon.entries.firstOrNull { it.key == its.text("icon") } ?: SectionIcon.GENERAL)
    }
    return PluginSetting(key, shown(row.getString("title")), kind, row.text("detail")?.let(::shown), section, row.optBoolean("enabled", true))
}

private fun Question.json(): JSONObject {
    require(title.isNotBlank() && action.isNotBlank()) { "A question needs a title and an action: $this" }
    return json("title" to title, "text" to text, "action" to action)
}

private fun question(json: JSONObject) = Question(shown(json.getString("title")), shownParagraphs(json.getString("text")), shown(json.getString("action")))

private fun Password.json(): JSONObject {
    require(title.isNotBlank()) { "A question for a password needs a title: $this" }
    return json("title" to title, "text" to text, "atLeast" to atLeast, "action" to action)
}

private fun password(json: JSONObject) = Password(
    shown(json.getString("title")), shownParagraphs(json.getString("text")), json.optInt("atLeast", 1).coerceIn(1, MAX_PASSWORD), json.text("action")?.let(::shown),
)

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
