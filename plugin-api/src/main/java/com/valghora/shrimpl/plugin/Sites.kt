package com.valghora.shrimpl.plugin

import android.app.PendingIntent
import org.json.JSONArray
import org.json.JSONObject
import java.security.cert.Certificate

/**
 * One setting of a site (docs/SHRIMPL_SPEC.md R17.3), by the [key] both sides know it by. What a value looks like never changes: a setting that
 * has to become another one gets another key. Where nothing else is said it is on or off ([SiteSettings.flag]).
 */
enum class SiteSetting(val key: String) {
    /** The hosts that open inside, each with its subdomains ([SiteSettings.texts]). */
    DOMAINS("domains"),

    /** The hosts of sign-in pages that open inside too ([SiteSettings.texts]). */
    SIGN_IN_DOMAINS("sign-in-domains"),

    /** Site layout: "auto", "desktop" or "mobile". */
    LAYOUT("layout"),

    /** The user agent to use instead of the one of [LAYOUT]; empty for none. */
    USER_AGENT("user-agent"),

    /** Whether a site that leads to an app store is asked for its desktop pages instead. */
    DESKTOP_INSTEAD_OF_STORE("desktop-instead-of-store"),

    /** Whether the user can switch [LAYOUT] where the site is open. */
    LAYOUT_SWITCH("layout-switch"),

    /** The icon's background, `#RRGGBB`. */
    ICON_BACKGROUND("icon-background"),

    /** The color of the icon's sign, `#RRGGBB` or "auto". */
    ICON_FOREGROUND("icon-foreground"),

    /** What the title bar is colored like: "system", "dynamic" (as the site) or "custom" ([TITLE_BAR_COLOR]). */
    TITLE_BAR("title-bar"),
    TITLE_BAR_COLOR("title-bar-color"),
    MICROPHONE("microphone"),
    CAMERA("camera"),
    NOTIFICATIONS("notifications"),
    LOCATION("location"),
    PROTECTED_MEDIA("protected-media"),

    /** Whether the site can open windows of its own. */
    WINDOWS("windows"),
    STAY_CONNECTED("stay-connected"),
    PAUSE_WITH_SCREEN_OFF("pause-with-screen-off"),
    PAUSE_IN_BATTERY_SAVER("pause-in-battery-saver"),

    /** "off", "ads" or "ads_and_trackers". */
    AD_BLOCKING("ad-blocking"),

    /** "dark" or "light". */
    DARK_MODE("dark-mode"),
    HIDE_APP_BANNERS("hide-app-banners"),

    /** Missing while the user has made no choice. */
    PULL_TO_REFRESH("pull-to-refresh"),

    /** What the user hid: a list of objects with "selector", for CSS, and "label". */
    HIDDEN_ELEMENTS("hidden-elements"),

    /**
     * The site's context menus as the user arranged them: an object with "link", "image" and "empty", one for each kind of press, "icons", whether
     * their items have icons, and "widgets", "theme" or "menu", the colors of their rows of buttons: the theme's, or the menu's grays. A menu that is
     * missing is as it comes. Each is a list of objects with an "id", in order: that of an item, "separator", or "submenu", which has a "name" and "items" of its own.
     */
    MENU("menu"),

    /** The size a window starts with, as an object with "width" and "height" in dp. */
    WINDOW_SIZE("window-size"),

    /** The smallest size of a window, as [WINDOW_SIZE]. */
    SMALLEST_WINDOW("smallest-window"),

    /** The site's own shortcuts: a list of objects with "label", "key" (the name of an Android `KEYCODE_`) and "modifiers" ("CTRL", "SHIFT", "ALT", "META"). */
    SHORTCUTS("shortcuts"),

    /** What opens a new window: an object with "key" and "modifiers". Missing for none. */
    NEW_WINDOW_SHORTCUT("new-window-shortcut"),
}

/** The settings the user chose for a site. One that an older Shrimpl doesn't send, or that has another type, reads as null. */
class SiteSettings(private val values: JSONObject) {
    fun text(setting: SiteSetting): String? = values.text(setting.key)
    fun flag(setting: SiteSetting): Boolean? = values.opt(setting.key) as? Boolean
    fun texts(setting: SiteSetting): List<String>? = (values.opt(setting.key) as? JSONArray)?.texts()

    /** Every setting as Shrimpl sent it, for the ones that are objects or lists of them. */
    fun json(): String = values.toString()

    companion object {
        /** Reads what [json] wrote; throws [PluginException]. */
        fun of(json: String): SiteSettings = reading { SiteSettings(JSONObject(json)) }
    }
}

/** What the plugin has to do for a site. */
enum class SiteAction(internal val key: String) {
    /** Make it ready to open, or bring what is there in line with the settings. */
    MAKE("make"),

    /**
     * The same, after removing what is there with all of the site's data: it can't be brought in line. An app that is signed with the plugin's own key
     * can be, so it is updated instead, and the user stays signed in. Before it removes one, the plugin looks whether Android lets it install apps, and ends with [SiteResult.NeedsPermission] otherwise: what was removed and can't be installed again leaves the user with nothing.
     */
    REPLACE("replace"),

    /** Remove it with all of its data. */
    REMOVE("remove"),
}

/**
 * A site Shrimpl wants something done for. [id] is a name Shrimpl made up for this site and this plugin alone, so that two plugins can't
 * find out that they have the same user. [files] by path go in the app's `assets/shrimpl/`, where Shrimpl finds
 * them again. An app also needs an activity that the launcher shows, or Shrimpl can't open it, and one that is exported with the action
 * [PluginApi.WEB_APP], or the Shrimpl from Google Play can't see it; [PluginTester.checkApp] looks for both. [icon] has the layers of an adaptive icon as PNG. For [SiteAction.REMOVE] only [id] and [app] are sure to be right.
 */
class Site(
    val id: String,
    val action: SiteAction,
    val name: String,
    val address: String,
    val settings: SiteSettings,
    /** What the app has to be, so that Shrimpl can tell on the device that it is there. */
    val app: SiteApp,
    val icon: SiteIcon?,
    val files: Map<String, ByteArray>,
)

/** The package an app has to have and the version code its new version has to have. The rest that it needs is with [Site]. */
class SiteApp(val packageName: String, val version: Int)

/** The layers of a site's icon, each a PNG; [notification] is white on nothing. */
class SiteIcon(val background: ByteArray, val foreground: ByteArray, val monochrome: ByteArray, val notification: ByteArray)

/** A step of the work on a site, which Shrimpl shows in its own words. One that a Shrimpl doesn't know shows as [WORKING]. */
enum class SiteStep(internal val key: String) {
    WORKING("working"),
    REMOVING("removing"),
    BUILDING("building"),
    SIGNING("signing"),
    CHECKING("checking"),
    INSTALLING("installing"),
    ;

    internal companion object {
        fun of(key: String?) = entries.firstOrNull { it.key == key } ?: WORKING
    }
}

/** How the work on a site ended. */
sealed interface SiteResult {
    /** Ready. [madeWith]: the version of what made it, when that isn't [MakerInfo.version]. */
    data class Done(val madeWith: Int? = null) : SiteResult

    /** The user turned it down. */
    data object Cancelled : SiteResult

    /** Android doesn't let the plugin install apps yet; [SiteJob.ask] can open Android's setting for that. */
    data object NeedsPermission : SiteResult

    /** [otherKey]: the app that is there is signed with another key, so it can only be replaced. */
    data class Failed(val why: String, val otherKey: Boolean = false) : SiteResult

    /** The plugin's process ended before it was done. Shrimpl looks on the device whether it worked all the same. */
    data object Interrupted : SiteResult
}

/** One piece of work, which can be for many sites: what [AppMaker.work] gets, and how it says how it goes. All can be called from any thread. */
interface SiteJob {
    /** Chosen by the [caller], so another one can have work with the same. */
    val id: String
    val sites: List<Site>

    /** The package of the Shrimpl that asked for it, as Android names it: there can be two on a device. */
    val caller: String

    fun step(site: Site, step: SiteStep)

    /**
     * Android asks the user something for [site]: Shrimpl opens [question], an activity of the plugin's own that draws nothing and
     * starts what asks. Null once it is answered.
     */
    fun ask(site: Site, question: PendingIntent?)

    /** The work on [site] ended. A site without a result when [AppMaker.work] returns has failed. */
    fun ended(site: Site, result: SiteResult)
}

/** What a plugin says about itself: a part for each [Ability] it has. */
class PluginInfo(
    /** For [Ability.MAKE_APPS]. */
    val maker: MakerInfo? = null,
)

/** What a plugin that makes apps says about that. */
class MakerInfo(
    /** The settings it follows; Shrimpl greys the others out. */
    val settings: Set<SiteSetting>,
    /** The version of what makes the apps; an app made with a lower one has an update. */
    val version: Int,
    /**
     * The certificate its apps are signed with, as [signerOf] has it; null before there is a key. All apps of a plugin have the same one: Shrimpl
     * compares it with each app that was made, and can update none that has another.
     */
    val signer: String?,
    /** Whether the user has a copy of that key. Shrimpl asks for one while they don't, as without it every app has to be replaced once the plugin was uninstalled. */
    val keyCopied: Boolean,
    /** Whether it can make an app for a site on the user's local network. */
    val localNetwork: Boolean,
    /** Whether Android asks the user about each app it installs or uninstalls. */
    val asks: Boolean,
    /** There is a key, but it can't be read. [signer] is null then, and the apps wait until the user imports a copy. */
    val keyUnreadable: Boolean = false,
) {
    init {
        require(signer == null || SIGNER.matches(signer)) { "signer has to be the certificate's SHA-256 in 64 lower-case hexadecimal digits, as signerOf() gives it: $signer" }
    }

    companion object {
        private val SIGNER = Regex("[0-9a-f]{64}")

        /** [certificate] as [signer] names it. */
        fun signerOf(certificate: Certificate): String = PluginManifest.sha256(certificate.encoded)
    }
}

/** The ability [Ability.MAKE_APPS] (docs/SHRIMPL_SPEC.md R17.3). */
interface AppMaker {
    suspend fun info(): MakerInfo

    /** Called before the first of some work: makes what [info] still lacks, such as the key, which may take a while. */
    suspend fun prepare(): MakerInfo = info()

    /** Does [job], and returns when nothing more happens. Cancelling the coroutine means that the user selected Cancel. */
    suspend fun work(job: SiteJob)
}
