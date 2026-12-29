package com.valghora.shrimpl.plugin

import android.util.Log

/** The names and limits both sides of the connection keep to (docs/SHRIMPL_SPEC.md R17). */
object PluginApi {
    /** The version of the connection itself. It rises only when an older side can't understand a newer one at all; an ability has a version of its own. */
    const val VERSION = 1

    /** The intent action of a plugin's service. */
    const val ACTION = "com.valghora.shrimpl.action.PLUGIN"

    /** The service's `<meta-data>` that names its description, an XML resource ([PluginManifest]). */
    const val META_DATA = "com.valghora.shrimpl.plugin"

    /**
     * The intent action that marks an app as a site's (docs/SHRIMPL_SPEC.md R17.3): an activity of each app a plugin makes has an intent filter with it,
     * and no category. The Shrimpl from Google Play sees only apps that have it. Nothing starts it.
     */
    const val WEB_APP = "com.valghora.shrimpl.action.WEB_APP"

    /** The most sites one piece of work can have. */
    const val MAX_SITES = 1_000

    /** The largest work and the largest file in it, unpacked. */
    const val MAX_WORK_BYTES = 256L * 1024 * 1024
    const val MAX_FILE_BYTES = 16 * 1024 * 1024

    /** The longest text of a plugin that Shrimpl shows; the rest is cut off. */
    const val MAX_TEXT = 500

    /** The longest name of a plugin that Shrimpl shows, which is part of many texts. */
    const val MAX_NAME = 30

    internal const val TAG = "ShrimplPlugin"
}

/** What a plugin can do for Shrimpl (docs/SHRIMPL_SPEC.md R17.2). Its manifest names each with [key] and the version it was written for. */
enum class Ability(val key: String, val version: Int) {
    /** Makes an app on the device for each of the user's sites ([AppMaker]). */
    MAKE_APPS("make-apps", 1),
}

/** Why something between Shrimpl and a plugin didn't work. Each has a [code] for the log and a plain sentence for whoever reads it. */
enum class PluginError(val code: String, val sentence: String) {
    /** The caller isn't a Shrimpl this plugin knows. */
    CALLER("caller", "Only Shrimpl can use this plugin."),
    TOO_NEW("too-new", "One side is too old to understand the other."),
    TOO_LARGE("too-large", "More was sent than the connection allows."),
    BAD_REQUEST("bad-request", "What was sent can't be read."),
    UNKNOWN_CALL("unknown-call", "The plugin doesn't know this call."),
    /** The plugin's own code threw. */
    FAILED("failed", "The plugin stopped with an error."),
    /** No answer within the time limit. */
    NO_ANSWER("no-answer", "The plugin doesn't answer."),
    /** Its process ended, also when that is because it was uninstalled; a new connection tells. */
    STOPPED("stopped", "The plugin's process ended."),
    /** There is no such plugin on the device. */
    GONE("gone", "The plugin is gone."),
    /** The user hasn't allowed it, or not all that it asks for by now. */
    NOT_ALLOWED("not-allowed", "The plugin isn't allowed."),
    ;

    companion object {
        /** The one with [code]; a code this version doesn't know is a failure like any other. */
        fun of(code: String?) = entries.firstOrNull { it.code == code } ?: FAILED
    }
}

/** A call between Shrimpl and a plugin that didn't work: [error] says how, [detail] more of it for the log. */
class PluginException(val error: PluginError, val detail: String? = null, cause: Throwable? = null) :
    Exception(if (detail == null) error.sentence else "${error.sentence} $detail", cause) {
    internal fun logged() = also { Log.w(PluginApi.TAG, "${error.code}: $message", cause) }
}
