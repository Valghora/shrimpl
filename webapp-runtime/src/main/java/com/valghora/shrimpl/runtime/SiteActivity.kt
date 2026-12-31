package com.valghora.shrimpl.runtime

import android.Manifest
import android.animation.ArgbEvaluator
import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.app.ActivityManager
import android.app.ActivityOptions
import android.app.Dialog
import android.app.DownloadManager
import android.app.PendingIntent
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.content.IntentSender
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Bitmap
import android.net.Uri
import android.net.http.SslError
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.os.Message
import android.os.SystemClock
import android.print.PrintAttributes
import android.print.PrintManager
import android.provider.MediaStore
import android.util.Log
import android.view.DragEvent
import android.view.Gravity
import android.view.KeyEvent
import android.view.KeyboardShortcutGroup
import android.view.KeyboardShortcutInfo
import android.view.Menu
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.webkit.GeolocationPermissions
import android.webkit.PermissionRequest
import android.webkit.RenderProcessGoneDetail
import android.webkit.ServiceWorkerClient
import android.webkit.SslErrorHandler
import android.webkit.URLUtil
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.PopupWindow
import android.widget.TextView
import android.window.OnBackInvokedCallback
import android.window.OnBackInvokedDispatcher
import androidx.activity.OnBackPressedCallback
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.animation.addListener
import androidx.core.content.ContextCompat
import androidx.core.graphics.toColorInt
import androidx.core.net.toUri
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.core.view.isVisible
import androidx.core.view.updateLayoutParams
import androidx.lifecycle.Lifecycle
import androidx.webkit.ScriptHandler
import androidx.webkit.UserAgentMetadata
import androidx.webkit.WebSettingsCompat
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import com.google.android.material.color.DynamicColors
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.valghora.shrimpl.core.CaptureChoice
import com.valghora.shrimpl.core.CertificateAnswer
import com.valghora.shrimpl.core.DesktopSessionController
import com.valghora.shrimpl.core.HexColor
import com.valghora.shrimpl.core.HitType
import com.valghora.shrimpl.core.KeyAction
import com.valghora.shrimpl.core.MenuAction
import com.valghora.shrimpl.core.Modifier
import com.valghora.shrimpl.core.PermissionPlan
import com.valghora.shrimpl.core.UaMode
import com.valghora.shrimpl.core.UrlClass
import com.valghora.shrimpl.core.WakeEvent
import com.valghora.shrimpl.core.adblock.FilterList
import com.valghora.shrimpl.core.adblock.HiddenElement
import com.valghora.shrimpl.core.adblock.HiddenElements
import com.valghora.shrimpl.core.profile.HeaderMode
import com.valghora.shrimpl.core.profile.MenuEntry
import com.valghora.shrimpl.core.profile.Profile
import com.valghora.shrimpl.core.profile.allowedOriginRules
import com.valghora.shrimpl.core.profile.newWindowShortcutSpec
import com.valghora.shrimpl.core.profile.sessionConfig
import com.valghora.shrimpl.core.profile.uaFeaturesActive
import com.valghora.shrimpl.core.records.LiveChanges
import com.valghora.shrimpl.core.records.LiveSettings
import java.io.File
import java.net.URISyntaxException
import java.security.MessageDigest
import java.util.Collections
import java.util.WeakHashMap
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import kotlin.concurrent.thread
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * A window of a site (docs/TEMPLATE_SPEC.md T3.1): a root FrameLayout built in code, holding one
 * [DesktopWebView], edge to edge (T3.2), with no action bar or XML layout. The app that shows the site makes an activity
 * of its own from it, which says what site that is.
 *
 * The app's manifest gives that activity the theme `SiteTheme` and the `configChanges` of the template's (T4.4), as a
 * window that is made anew loses its page. The library's own colors are Material's until the app applies the wallpaper's
 * (`DynamicColors`).
 */
abstract class SiteActivity : AppCompatActivity() {

    /** The site this window shows, from the intent Android gave it; null when the site is gone, and the window closes. */
    protected abstract fun site(): SiteSession?

    /** What [site] answered as the window opened. */
    // Invariant: nothing uses it before onCreate, or where [closed] says there is none.
    protected lateinit var session: SiteSession
        private set
    private val profile get() = session.profile

    /** There was no site to show, so the window never had anything in it. */
    protected val closed: Boolean get() = !::session.isInitialized

    /** The site as this window shows it, apart from the live settings, which it takes at once. */
    private lateinit var shownAs: Profile

    // ----- What the app adds to its windows -----

    /** The window shows, or Android allowed the page the microphone or camera: with Stay connected, the time to keep the page connected (T8.5). */
    protected open fun keepConnected() = Unit

    /** The window closed for good, so its page needs no connection any more (T8.5). */
    protected open fun releaseConnection() = Unit

    /**
     * What a desktop window's title bar shows between Android's own buttons, over the header color; null leaves it empty
     * (T3.2). The window calls it once, as it opens, and keeps the view as high as the bar.
     */
    protected open fun createTitleBar(): View? = null

    /** The header has [color], which is [dark] or not, from now on: what [createTitleBar] made has to be readable on it. */
    protected open fun headerChanged(color: Int, dark: Boolean) = Unit

    /** How Recents shows the window, whose header has [color]: by the site's name (R7.2). */
    protected open fun taskDescription(color: Int): ActivityManager.TaskDescription =
        ActivityManager.TaskDescription.Builder().setLabel(profile.name).setPrimaryColor(color).setBackgroundColor(color).build()

    /** The page is now at [address], also when it moved there without a load. */
    protected open fun addressChanged(address: String) = Unit

    /** Where a window that has no page to restore opens, such as the address it had before; only one of the site's own counts. Null is the start page (T6.8). */
    protected open fun addressToOpen(): String? = null

    protected lateinit var prefs: SessionPrefs
        private set
    private lateinit var controller: DesktopSessionController

    /** Saves the files pages make themselves (T6.15), for the main window and its popups. */
    private lateinit var pageDownloads: PageDownloadBridge

    /** The Web Share API for the main window and its popups (T6.16). */
    private lateinit var shareBridge: ShareBridge

    /** Open and Save dialogs with file handles for the main window and its popups (T6.17). */
    private lateinit var fileAccess: FileAccessBridge

    /** Dark mode for the main window (T6.21). */
    private lateinit var darkTheme: DarkTheme
    private lateinit var root: FrameLayout
    private lateinit var loadingBar: LoadingBar

    /** Esc stopped a load (T6.23), so its release is the app's too. */
    private var escStoppedLoad = false
    private lateinit var webView: DesktopWebView
    private lateinit var workspaceMonitor: WorkspaceMonitor

    /** Resolved once in onCreate; changed only by the store-redirect fallback and the UA toggle. */
    private lateinit var resolvedMode: UaMode
    private var isLargeOrPc = false

    /** Holds the main WebView and pulls its page down to reload (T5.12). */
    private lateinit var pullLayout: PullToRefreshLayout
    private var webViewAlive = false
    private var nightMode = Configuration.UI_MODE_NIGHT_UNDEFINED
    private val barsBackground = BarsBackground()

    /** The window has a caption bar (a desktop window); the Dynamic header applies only without one. */
    private var hasCaptionBar = false

    /** The page's top and bottom edge colors, once the Dynamic header's script reported them. */
    private var pageColors: Pair<Int, Int>? = null

    /**
     * A page has shown, so the WebView's background is white from now on, for pages without one of their own
     * (T3.3). A load that brought no page doesn't count.
     */
    private var pageShown = false

    /** Cross-fades the bars to new page colors. */
    private var barsAnimator: ValueAnimator? = null
    private val popups = mutableListOf<Popup>()

    private var originalUaMetadata: UserAgentMetadata? = null
    private val uaMetadataChanged: MutableSet<WebView> = Collections.newSetFromMap(WeakHashMap())
    private var uaMetadataState = "default"
    private var uaMetadataUnsupportedLogged = false

    private var storeWindowArmed = true
    private var storeWindowOpenedAt = 0L

    private var fileChooserCallback: ValueCallback<Array<Uri>>? = null

    /** The files the camera writes to for the open chooser (T6.4); the one it filled is the result. */
    private var cameraFiles: List<Pair<File, Uri>> = emptyList()

    /** A file chooser waiting for Android's camera permission (T6.4). */
    private var pendingChooser: (() -> Unit)? = null
    private var pendingPermissionRequest: PermissionRequest? = null
    private var pendingPermissionResources: List<String> = emptyList()

    /** Back goes back in the page history while it can (T5.6); kept in sync in `doUpdateVisitedHistory`. */
    private val backCallback = object : OnBackPressedCallback(false) {
        override fun handleOnBackPressed() {
            webView.goBack()
        }
    }

    // ----- Full-screen video (T6.13; desktop app quality: Request_Fullscreen_Mode, Keyboard_Exit) -----

    /** The page's full-screen element (a video, usually) while it is shown over the window. */
    private var fullscreenView: View? = null
    private var fullscreenCallback: WebChromeClient.CustomViewCallback? = null

    /** The window itself was made full screen (it was a desktop or split-screen window). */
    private var requestedFullscreenMode = false

    /**
     * A back gesture leaves full screen first (T6.13, T5.6): registered on the window at overlay priority
     * while full screen shows. A Back key is caught in [dispatchKeyEvent] instead, since WebView's
     * full-screen view would swallow it (docs/BUILD_NOTES.md "Back in full screen").
     */
    private val fullscreenBackCallback = OnBackInvokedCallback { leaveFullscreen(notifyPage = true) }

    private val fileChooserLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            val callback = fileChooserCallback ?: return@registerForActivityResult
            fileChooserCallback = null
            val shot = cameraFiles.filter { (file, _) -> file.length() > 0 }.map { it.second }
            cameraFiles.forEach { (file, _) -> if (file.length() == 0L) file.delete() }
            cameraFiles = emptyList()
            val picked = if (result.resultCode == RESULT_OK) collectUris(result.data)?.filter { it !in shot } else null
            val uris = picked.orEmpty() + if (result.resultCode == RESULT_OK) shot else emptyList()
            callback.onReceiveValue(uris.takeIf { it.isNotEmpty() }?.toTypedArray())
        }

    private val cameraPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { runPendingChooser() }

    private val mediaPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { finishMediaRequest() }

    /** A page's location request waiting for Android's location permission prompt. */
    private var pendingGeolocation: Pair<String, GeolocationPermissions.Callback>? = null

    private val locationPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { finishGeolocation() }

    /** The address that failed for want of Android's local network permission (T6.24), until it loads again. */
    private var localNetworkUrl: String? = null

    /** The app loaded such a page again by itself in this window (T6.24). */
    private var localNetworkReloaded = false

    private val localNetworkPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { finishLocalNetwork() }

    /** The question over the page, while it shows: one explaining a permission (T6.5), or about a certificate (T6.25). */
    private var questionDialog: AlertDialog? = null

    /** The last question that explained a permission a page wants, which the page may take back. */
    private var permissionQuestion: AlertDialog? = null

    /** Permissions whose "off" message this window showed already: once each per window (T6.5). */
    private val offShown = mutableSetOf<String>()

    /** As [offShown], for those the user refused the site ([showRefused]): once allowed, Android may still have them off. */
    private val refusedShown = mutableSetOf<String>()

    /** Android's notification question is open (T7.5). It turns down any other asked meanwhile, as if the user had. */
    private var askingForNotifications = false

    private val notificationPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) {
            askingForNotifications = false
            localNetworkUrl?.toUri()?.let(::askForLocalNetwork)
        }

    // ----- Lifecycle -----

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        session = site() ?: return finishAndRemoveTask()
        shownAs = profile
        prefs = SessionPrefs(this, session.name)
        pageHost = session.startHost
        // T5.7: page text starts at the system font size (accessibility skill), not a fixed 100 %.
        controller = DesktopSessionController(prefs, prefs, profile.sessionConfig(), fontScalePercent(), optionStore = prefs)
        // T5.8: a new build carries the settings Shrimpl has now, which include the panel's choices.
        controller.startBuild(session.host.build)
        settingsLink = session.host.settingsLink(session)
        appOptions = AppOptions(this, OptionsHost())
        // T6.19, T6.21: what App options changed in this build holds until Shrimpl's answer replaces it.
        session.takeSettings(LiveSettings.of(prefs.liveChoices.applyTo(profile)))
        controller.pauseOnPowerSave(profile.pauseOnPowerSave)
        controller.runWithScreenOff(profile.sessionConfig().runWithScreenOff)
        session.adBlocker.start()
        watchServiceWorkers()
        pageDownloads = PageDownloadBridge(session, controller, ::inSight, ::tell)
        shareBridge = ShareBridge(this, session, controller)
        fileAccess = FileAccessBridge(this, session, controller)

        isLargeOrPc = packageManager.hasSystemFeature(PackageManager.FEATURE_PC) ||
            resources.configuration.smallestScreenWidthDp >= 600
        val resolution = controller.resolveUa(
            profile.userAgentMode,
            isLargeOrPc,
            prefs.userChoice,
            prefs.learnedDesktop,
            profile.userAgentOverride,
        )
        resolvedMode = resolution.mode

        webView = DesktopWebView(DarkTheme.siteContext(this, profile.darkMode.isOn())).also(session.host.storage::claim)
        session.host.shared.timers.set(webView, awake = true)
        root = FrameLayout(this)
        pullLayout = PullToRefreshLayout(this).apply {
            addView(webView, ViewGroup.LayoutParams(MATCH_PARENT, MATCH_PARENT))
            // T5.12: read at each touch, so a live setting or the panel's switch applies to the next pull.
            canPull = {
                profile.pullToRefreshOn(hasFinePointer(this@SiteActivity)) && fullscreenView == null &&
                    !(::elementHider.isInitialized && elementHider.isShowing)
            }
            setOnRefreshListener { reload() }
        }
        root.addView(pullLayout, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        loadingBar = LoadingBar(this)
        root.addView(loadingBar.view)
        setContentView(root)
        titleBar = createTitleBar()?.also {
            // Over the root rather than in it: the root is padded by the bar's height.
            it.visibility = View.GONE
            addContentView(it, FrameLayout.LayoutParams(MATCH_PARENT, 0))
        }
        webViewAlive = true

        nightMode = resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK
        root.background = barsBackground
        applyHeaderColors()
        // T3.2: pad for the system bars, caption bar, display cutout and IME, and consume them.
        ViewCompat.setOnApplyWindowInsetsListener(root) { view, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.captionBar() or
                    WindowInsetsCompat.Type.displayCutout() or WindowInsetsCompat.Type.ime(),
            )
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            barsBackground.topHeight = bars.top
            placeTitleBar(insets)
            val caption = insets.getInsets(WindowInsetsCompat.Type.captionBar()).top > 0
            if (caption != hasCaptionBar) {
                hasCaptionBar = caption
                applyHeaderColors()
            } else {
                barsBackground.invalidateSelf()
            }
            WindowInsetsCompat.CONSUMED
        }

        configureMainWebView()
        Log.i(
            profile.appId,
            "UA mode=${resolvedMode.name} reason=${resolution.reason.label} metadata=$uaMetadataState",
        )

        workspaceMonitor = WorkspaceMonitor(this, controller, ::onWakeEvent)
        workspaceMonitor.register()

        // T6.8: the start URL loads only when no history was restored.
        val restored = savedInstanceState?.getBundle(STATE_WEBVIEW)?.let { webView.restoreState(it) }
        // A window that starts anew, because its page crashed say, goes to the start page: the address could crash it again.
        if (restored == null) webView.loadUrl(addressToOpen().takeIf { savedInstanceState == null }?.takeIf { controller.classify(it) == UrlClass.INTERNAL } ?: profile.startUrl)
        if (savedInstanceState == null && profile.allowNotifications) requestNotificationPermissionIfNeeded()
    }

    override fun onStart() {
        super.onStart()
        // T8.4: only what onStop paused.
        // Invariant: lifecycle methods never call pauseTimers() or resumeTimers(); they are process-wide (T8.4).
        if (pausedWhileHidden && webViewAlive) webView.onResume()
        pausedWhileHidden = false
        // T8.5: Android lets the app start its foreground service only while a window shows.
        if (profile.stayConnected) keepConnected()
        // T8.4: Android may have frozen the app while it was hidden, and a site that thinks it never left
        // would wait for its next heartbeat to find its connection gone.
        if (hiddenSinceStop && webViewAlive && controller.isAwake) webView.evaluateJavascript(WAKE_SCRIPT, null)
        hiddenSinceStop = false
        tellUntold()
        // T6.24: the user may be back from allowing it in Android's settings.
        loadFromLocalNetwork()
    }

    /** The user came to this window, maybe from this app's settings in Shrimpl, whose window can be beside it (T5.9). */
    override fun onTopResumedActivityChanged(isTopResumedActivity: Boolean) {
        super.onTopResumedActivityChanged(isTopResumedActivity)
        if (!isTopResumedActivity || closed) return
        settingsLink.fetch(::applyAnswer)
        settingsLink.findShrimpl { installed ->
            if (installed == shrimplInstalled) return@findShrimpl
            shrimplInstalled = installed
            optionsPanel?.refresh()
        }
    }

    override fun onStop() {
        super.onStop()
        // App options can still be open, and Android may end the app from here on without a word.
        sendOptionChanges()
        flushCookies()
        hiddenSinceStop = true
        if (!profile.stayConnected && webViewAlive) {
            webView.onPause()
            pausedWhileHidden = true
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        // With another start address the window opens there.
        if (webViewAlive && profile.startUrl == shownAs.startUrl) {
            val state = Bundle()
            webView.saveState(state)
            outState.putBundle(STATE_WEBVIEW, state)
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        controller.fontScaleChanged(fontScalePercent())
        if (webViewAlive) applyZoom(webView)
        val newNightMode = newConfig.uiMode and Configuration.UI_MODE_NIGHT_MASK
        if (newNightMode != nightMode) {
            nightMode = newNightMode
            renewTheme()
            applyHeaderColors()
            messages.restyle()
        }
        optionsPanel?.onConfigurationChanged()
        questionDialog?.let { DialogWidth.fit(it, newConfig) }
    }

    /**
     * Gives the activity the light or dark theme the device has now (T3.1). Android doesn't for one that stays through
     * the change, and rebasing the theme isn't enough: the wallpaper's colors were applied to it as their light or dark
     * version (docs/BUILD_NOTES.md, "The activity's theme after a theme change").
     */
    private fun renewTheme() {
        theme.applyStyle(R.style.SiteTheme, true)
        DynamicColors.applyToActivityIfAvailable(this)
    }

    /** Every WebView is removed from its parent and destroyed (T6.9); pending page requests are turned down. */
    override fun onDestroy() {
        if (closed) return super.onDestroy()
        session.adBlocker.forget(hidingListener)
        contextPopup?.dismiss()
        workspaceMonitor.unregister()
        popups.toList().forEach { it.destroy() }
        questionDialog?.dismiss()
        // The panel's dismiss listener runs after this, once the sender has stopped, so its changes go now.
        sendOptionChanges()
        optionsPanel?.dismiss()
        settingsLink.shutdown() // a change already sent still reaches Shrimpl
        pendingPermissionRequest?.deny()
        pendingPermissionRequest = null
        fileChooserCallback?.onReceiveValue(null)
        fileChooserCallback = null
        pendingChooser = null
        if (::fileAccess.isInitialized) fileAccess.release()
        if (::darkTheme.isInitialized) darkTheme.release()
        // T8.5: a window recreated for a configuration change keeps its task, and the service with it.
        if (!isChangingConfigurations) releaseConnection()
        destroyMainWebView()
        super.onDestroy()
    }

    private fun destroyMainWebView() {
        if (!webViewAlive) return
        webViewAlive = false
        pageDownloads.pageGone(webView)
        pullLayout.removeView(webView)
        session.host.shared.timers.closing(webView)
        webView.destroy()
    }

    // ----- Window, insets and theme (docs/TEMPLATE_SPEC.md T3) -----

    /**
     * The window and caption bar color: the custom color, else the system surface color for the
     * current light or dark theme (also for Dynamic, whose page colors only reach the system bars).
     */
    protected fun currentHeaderColor(): Int = when {
        profile.headerMode == HeaderMode.CUSTOM -> profile.headerColor.toColorInt()
        nightMode == Configuration.UI_MODE_NIGHT_YES -> getColor(android.R.color.system_surface_container_dark)
        else -> getColor(android.R.color.system_surface_container_light)
    }

    /** The title bar's content, for an app that has one. */
    private var titleBar: View? = null

    /** Lays the title bar's content out between Android's own parts of the bar (T3.2), which [WindowInsets.getBoundingRects] tells. */
    private fun placeTitleBar(insets: WindowInsetsCompat) {
        val content = titleBar ?: return
        val height = insets.getInsets(WindowInsetsCompat.Type.captionBar()).top
        content.isVisible = height > 0
        if (height == 0) return
        val width = windowManager.currentWindowMetrics.bounds.width()
        val taken = insets.toWindowInsets()?.getBoundingRects(WindowInsets.Type.captionBar()).orEmpty()
        val (left, right) = taken.partition { it.centerX() < width / 2 }
        content.updateLayoutParams<FrameLayout.LayoutParams> {
            this.height = height
            leftMargin = left.maxOfOrNull { it.right } ?: 0
            rightMargin = right.minOfOrNull { width - it.left } ?: 0
        }
    }

    private fun isDark(color: Int) = HexColor.isDark(color and 0xFFFFFF)

    private fun barStyle(color: Int) = if (isDark(color)) SystemBarStyle.dark(TRANSPARENT) else SystemBarStyle.light(TRANSPARENT, TRANSPARENT)

    /** The page's edge colors arrived or changed; with a Dynamic header and no caption bar, the bars fade to them. */
    private fun onPageColors(top: Int, bottom: Int) {
        if (pageColors == top to bottom) return
        pageColors = top to bottom
        tintLoadingBar()
        if (profile.headerMode == HeaderMode.DYNAMIC && !hasCaptionBar) fadeBarsTo(top, bottom)
    }

    private fun fadeBarsTo(top: Int, bottom: Int) {
        val fromTop = barsBackground.top
        val fromBottom = barsBackground.bottom
        barsAnimator?.let {
            barsAnimator = null
            it.cancel()
        }
        val evaluator = ArgbEvaluator()
        barsAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = BAR_FADE_MS
            addUpdateListener { animation ->
                barsBackground.top = evaluator.evaluate(animation.animatedFraction, fromTop, top) as Int
                barsBackground.bottom = evaluator.evaluate(animation.animatedFraction, fromBottom, bottom) as Int
                barsBackground.invalidateSelf()
            }
            // At the end, the final colors and the bar icon styles are applied.
            addListener(onEnd = { animation ->
                if (barsAnimator === animation) {
                    barsAnimator = null
                    applyHeaderColors()
                }
            })
            start()
        }
    }

    /**
     * The loading bar (T6.23) takes the header color where it stands out from the page's top: the page's
     * own color once known, else white, or near black with Dark mode on. Elsewhere it is white or black.
     */
    private fun tintLoadingBar() {
        val under = pageColors?.first ?: if (profile.darkMode.isOn()) PAGE_DARK else PAGE_LIGHT
        loadingBar.tint(currentHeaderColor(), under)
    }

    private fun applyHeaderColors() {
        barsAnimator?.let {
            barsAnimator = null
            it.cancel()
        }
        val color = currentHeaderColor()
        val dark = isDark(color)
        // Dynamic, without a caption bar (phones, full-screen tablets): the status bar takes the page's
        // top color and the navigation bar its bottom color, each with readable icons.
        val page = pageColors?.takeIf { profile.headerMode == HeaderMode.DYNAMIC && !hasCaptionBar }
        val top = page?.first ?: color
        val bottom = page?.second ?: color

        enableEdgeToEdge(statusBarStyle = barStyle(top), navigationBarStyle = barStyle(bottom))

        barsBackground.top = top
        barsBackground.bottom = bottom
        barsBackground.invalidateSelf()
        // A page without a background has black text, which a dark header color would hide.
        webView.setBackgroundColor(if (pageShown) android.graphics.Color.WHITE else color)
        tintLoadingBar()

        val mask = WindowInsetsController.APPEARANCE_TRANSPARENT_CAPTION_BAR_BACKGROUND or
            WindowInsetsController.APPEARANCE_LIGHT_CAPTION_BARS
        val appearance = WindowInsetsController.APPEARANCE_TRANSPARENT_CAPTION_BAR_BACKGROUND or
            if (dark) 0 else WindowInsetsController.APPEARANCE_LIGHT_CAPTION_BARS
        window.insetsController?.setSystemBarsAppearance(appearance, mask)
        WindowInsetsControllerCompat(window, root).apply {
            isAppearanceLightStatusBars = !isDark(top)
            isAppearanceLightNavigationBars = !isDark(bottom)
        }

        setTaskDescription(taskDescription(color))
        headerChanged(color, dark)
    }

    // ----- WebView setup (T5, T6) -----

    /** Settings, clients and input for the main WebView: focusable at start (T5.1), drops allowed (T5.2). */
    private fun configureMainWebView() {
        applyWebSettings(webView, resolvedMode)
        configureCookies(webView)
        webView.webViewClient = MainClient()
        webView.webChromeClient = AppChromeClient(popup = null)
        webView.setDownloadListener { url, _, contentDisposition, mimeType, _ ->
            download(webView, url, contentDisposition, mimeType)
        }

        webView.isFocusable = true
        webView.isFocusableInTouchMode = true
        webView.requestFocus()
        webView.setOnDragListener { _, event ->
            if (event.action == DragEvent.ACTION_DROP) requestDragAndDropPermissions(event)
            false
        }
        webView.contextMenuHandler = ::showContextMenu
        webView.textMenuSettings = ::showAppOptions
        onBackPressedDispatcher.addCallback(this, backCallback)
        // Ctrl + mouse wheel (or trackpad scroll) zooms like Ctrl +/- (T5.7, Tier 2 Content_Zoom); pinch
        // zoom is WebView's own.
        webView.setOnGenericMotionListener { _, event ->
            if (event.actionMasked != MotionEvent.ACTION_SCROLL || event.metaState and KeyEvent.META_CTRL_ON == 0) return@setOnGenericMotionListener false
            // Only a whole notch that changes the zoom lays the page out again.
            controller.scrollZoom(event.getAxisValue(MotionEvent.AXIS_VSCROLL))?.let { zoomChanged() }
            true
        }
        if (profile.allowNotifications) NotificationBridge(session, controller).install(webView)
        pageDownloads.install(webView)
        shareBridge.install(webView)
        fileAccess.install(webView)
        // Also without a Dynamic header, which is a live setting: its colors are then known as it is chosen (T3.3).
        PageColors(session, controller, ::onPageColors).install(webView)
        session.adBlocker.observe(hidingListener)
        installHiding()
        PressMenuBridge(session, controller, ::onPagePress).install(webView)
        PageScrollBridge(session, controller, pullLayout).install(webView)
        elementHider = ElementHider(this, webView, root, session, controller, ::onElementHidden) { tell(AppMessage(getString(R.string.site_hide_nothing), MessageTone.INFO)) }
        elementHider.installRules(profile.hiddenElements)
        darkTheme = DarkTheme(this, session, controller)
        darkTheme.install(webView)
    }

    /** The element-hiding script on the main WebView now (T6.20), replaced whenever the lists change. */
    private var hidingScript: ScriptHandler? = null

    private val hidingListener: () -> Unit = { installHiding() }

    /**
     * Swaps the hiding script for the current one (T6.20), and hides the page already showing,
     * which a document-start script only reaches on its next load. Removing it on Off leaves the page
     * as it is until the reload that setting Ad blocking to Off makes.
     */
    private fun installHiding() {
        if (!webViewAlive) return
        hidingScript?.remove()
        hidingScript = null
        val on = FilterList.anyForSettings(profile.adBlocking, profile.hideAppBanners)
        val script = session.adBlocker.hidingScript?.takeIf { on } ?: return
        // Invariant: one nested isFeatureSupported check per androidx.webkit call (T1.3).
        if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
            hidingScript = WebViewCompat.addDocumentStartJavaScript(webView, script, profile.allowedOriginRules)
            webView.evaluateJavascript(script, null)
        }
    }

    /** The only place WebView settings and the user agent are configured (T6.1). */
    @SuppressLint("SetJavaScriptEnabled")
    private fun applyWebSettings(webView: WebView, mode: UaMode) {
        val settings = webView.settings
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = true
        settings.mediaPlaybackRequiresUserGesture = false
        settings.setSupportMultipleWindows(true)
        settings.javaScriptCanOpenWindowsAutomatically = true
        settings.allowFileAccess = false
        settings.allowContentAccess = false
        settings.setSupportZoom(true)
        settings.builtInZoomControls = true
        settings.displayZoomControls = false

        settings.userAgentString = controller.buildUserAgent(
            WebSettings.getDefaultUserAgent(this),
            mode,
            profile.userAgentOverride,
        )

        if (mode == UaMode.DESKTOP && profile.userAgentOverride.isEmpty()) {
            if (WebViewFeature.isFeatureSupported(WebViewFeature.USER_AGENT_METADATA)) {
                val current = WebSettingsCompat.getUserAgentMetadata(settings)
                if (webView !in uaMetadataChanged) originalUaMetadata = originalUaMetadata ?: current
                val brands = desktopBrands(current.brandVersionList)
                val desktop = UserAgentMetadata.Builder(current)
                    .apply { if (brands.isNotEmpty()) setBrandVersionList(brands) }
                    .setPlatform("Windows")
                    .setPlatformVersion("10.0.0")
                    .setArchitecture("x86")
                    .setBitness(64)
                    .setMobile(false)
                    .setModel("")
                    .setWow64(false)
                    .apply {
                        // Invariant: one nested isFeatureSupported check per androidx.webkit call (T1.3).
                        if (WebViewFeature.isFeatureSupported(WebViewFeature.USER_AGENT_METADATA_FORM_FACTORS)) {
                            setFormFactors(listOf(UserAgentMetadata.FORM_FACTOR_DESKTOP))
                        }
                    }
                    .build()
                WebSettingsCompat.setUserAgentMetadata(settings, desktop)
                uaMetadataChanged += webView
                uaMetadataState = "applied"
            } else {
                if (!uaMetadataUnsupportedLogged) {
                    uaMetadataUnsupportedLogged = true
                    Log.w(profile.appId, "WebView lacks USER_AGENT_METADATA; desktop UA metadata not applied")
                }
                uaMetadataState = "unsupported"
            }
            val overview = !isLargeOrPc
            settings.useWideViewPort = overview
            settings.loadWithOverviewMode = overview
        } else {
            val original = originalUaMetadata
            if (webView in uaMetadataChanged && original != null &&
                WebViewFeature.isFeatureSupported(WebViewFeature.USER_AGENT_METADATA)
            ) {
                WebSettingsCompat.setUserAgentMetadata(settings, original)
            }
            uaMetadataChanged -= webView
            uaMetadataState = "default"
            settings.useWideViewPort = false
            settings.loadWithOverviewMode = false
        }
        applyZoom(webView)
    }

    /**
     * Zooms [webView] to the zoom the user picked (T5.7). A page laid out at the window's width zooms
     * whole, as in a desktop browser: its scale sets how many CSS pixels the window is wide, so the page
     * reflows and its media queries answer, and its text follows only the system font size. A wide
     * overview (desktop on a small screen, T6.1) keeps fitting the page to the window, so there the zoom
     * goes to the text. Pinch zoom stays WebView's own, on top of the zoom, until the next page.
     */
    private fun applyZoom(webView: WebView) {
        val overview = webView.settings.useWideViewPort
        webView.settings.textZoom = controller.textZoom(overview)
        // 0 is WebView's default scale: the fit to the window of the overview.
        val scale = if (overview) 0 else (resources.displayMetrics.density * controller.zoom).roundToInt()
        webView.setInitialScale(scale)
    }

    private fun configureCookies(view: WebView) {
        session.host.storage.cookies.apply {
            setAcceptCookie(true)
            setAcceptThirdPartyCookies(view, true)
        }
    }

    // ----- Navigation routing (T6.6, T6.10) -----

    /** Returns true when the main-frame navigation is handled here instead of loading in place (T6.6, T6.10). */
    private fun routeMainFrame(url: String): Boolean {
        if (applyStoreRedirectFallback(url)) return true
        return when (controller.classify(url)) {
            UrlClass.INTERNAL, UrlClass.OAUTH, UrlClass.PASSTHROUGH -> refuses(url)
            UrlClass.EXTERNAL -> {
                openExternal(url)
                true
            }
            UrlClass.SPECIAL_SCHEME -> {
                openSpecialScheme(url)
                true
            }
            UrlClass.BLOCKED -> true
        }
    }

    /** Whether the page at [url] is on a local network the app keeps from this site (T1.4), which a message says then. */
    private fun refuses(url: String): Boolean {
        if (session.mayReach(url.toUri())) return false
        tellRefused(url)
        return true
    }

    private fun tellRefused(url: String) =
        tell(AppMessage(getString(R.string.site_local_network_refused), MessageTone.ERROR, R.string.site_menu_open_link) { openExternal(url) })

    /** When the window last went back from a refused page by itself. */
    private var leftRefusedAt = 0L

    /**
     * Goes back from the page at [url], which was refused only once it had taken the place of the one before: WebView asks
     * nobody before it opens a page with a form's POST, and learns by itself that a public name leads to the local network.
     * WebView goes back to no page that sent its form without a tap, so that is the start page then. Not twice in a row, or
     * a page that opens it as it loads would never come to rest.
     */
    private fun leaveRefused(url: String) {
        tellRefused(url)
        val now = SystemClock.elapsedRealtime()
        if (now - leftRefusedAt > REFUSED_AGAIN_MS) {
            if (webView.canGoBack()) webView.goBack() else webView.loadUrl(profile.startUrl)
        }
        leftRefusedAt = now
    }

    private fun applyStoreRedirectFallback(url: String): Boolean {
        if (!profile.uaStoreRedirectFallback || !profile.uaFeaturesActive) return false
        if (resolvedMode != UaMode.MOBILE || prefs.userChoice != null || prefs.learnedDesktop) return false
        val windowOpen = storeWindowOpenedAt != 0L &&
            SystemClock.elapsedRealtime() - storeWindowOpenedAt <= STORE_REDIRECT_WINDOW_MS
        if (!windowOpen || !controller.isStoreRedirect(url)) return false
        prefs.learnedDesktop = true
        resolvedMode = UaMode.DESKTOP
        applyWebSettings(webView, UaMode.DESKTOP)
        webView.loadUrl(profile.startUrl)
        Log.i(profile.appId, "Store redirect on a mobile UA; switched to desktop UA")
        return true
    }

    private fun openExternal(url: String) {
        startSafely(Intent(Intent.ACTION_VIEW, url.toUri()).addCategory(Intent.CATEGORY_BROWSABLE))
    }

    private fun openSpecialScheme(url: String) {
        if (!url.startsWith("intent:", ignoreCase = true)) {
            startSafely(Intent(Intent.ACTION_VIEW, url.toUri()).addCategory(Intent.CATEGORY_BROWSABLE))
            return
        }
        val intent = try {
            Intent.parseUri(url, Intent.URI_INTENT_SCHEME)
        } catch (_: URISyntaxException) {
            return
        }
        // A page wrote this intent: it may name any app, but not one of this app's components, and it
        // can't pass on access to this app's files (android-intent-security skill; Chrome does the same).
        intent.component = null
        intent.selector = null
        intent.flags = intent.flags and URI_GRANT_FLAGS.inv()
        intent.addCategory(Intent.CATEGORY_BROWSABLE)
        try {
            startActivity(intent)
        } catch (_: SecurityException) {
            // The page named an activity this app may not start, a permission-protected one say.
            fail(R.string.site_link_no_app)
        } catch (_: ActivityNotFoundException) {
            val fallback = intent.getStringExtra(EXTRA_BROWSER_FALLBACK_URL)
            if (fallback != null && isHttpUrl(fallback)) {
                when (controller.classify(fallback)) {
                    UrlClass.INTERNAL, UrlClass.OAUTH -> webView.loadUrl(fallback)
                    else -> openExternal(fallback)
                }
            } else {
                fail(R.string.site_link_no_app)
            }
        }
    }

    /** Starts [intent], which a page's link built; no app, or one this app may not start, is a message. */
    private fun startSafely(intent: Intent) {
        try {
            startActivity(intent)
        } catch (_: ActivityNotFoundException) {
            fail(R.string.site_link_no_app)
        } catch (_: SecurityException) {
            fail(R.string.site_link_no_app)
        }
    }

    private inner class MainClient : WebViewClient() {
        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
            if (!request.isForMainFrame) return false
            if (routeMainFrame(request.url.toString())) return true
            opening = request.url.withoutFragment()
            return false
        }

        /**
         * Blocks ads (T6.19), on WebView's network thread: it touches only volatile state there
         * ([SiteSession.profile], [pageHost], [opening], [AdBlocker]'s filter) and [DesktopSessionController.classify].
         */
        override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
            if (request.isForMainFrame) opening = request.url.withoutFragment()
            return session.intercept(request, controller, pageHost)
        }

        override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) {
            opened(url)
            dropCertificateQuestion()
            unopened?.message?.let(::takeBack)
            unopened = null
            url?.toUri()?.host?.let { pageHost = it }
            pageDownloads.pageGone(view)
            elementHider.onPageStarted()
            if (storeWindowArmed) {
                storeWindowArmed = false
                storeWindowOpenedAt = SystemClock.elapsedRealtime()
            }
        }

        override fun doUpdateVisitedHistory(view: WebView, url: String?, isReload: Boolean) {
            backCallback.isEnabled = view.canGoBack()
            url?.let(::addressChanged)
        }

        override fun onPageCommitVisible(view: WebView, url: String?) {
            if (!pageShown) {
                pageShown = true
                view.setBackgroundColor(android.graphics.Color.WHITE)
            }
            // T5.12: the reloaded page shows; the loading bar carries on with the rest.
            pullLayout.isRefreshing = false
        }

        override fun onPageFinished(view: WebView, url: String?) {
            loadingBar.finished()
            pullLayout.isRefreshing = false
            // The empty answer in place of a page that may not open.
            if (url != null && !session.mayReach(url.toUri())) leaveRefused(url)
            offerOptionsHint()
        }

        /** The site is on the local network, which Android 17 keeps from an app without its permission (T6.24). */
        override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
            if (!request.isForMainFrame || LOCAL_NETWORK_ERROR !in error.description) return
            if (session.mayUseLocalNetwork) askForLocalNetwork(request.url) else view.post { if (webViewAlive) leaveRefused(request.url.toString()) }
        }

        /** The page the window is opening may ask about its certificate (T6.25); what a page loads may not. */
        override fun onReceivedSslError(view: WebView, handler: SslErrorHandler, error: SslError) =
            answerCertificate(handler, error, isPage = error.url.toUri().withoutFragment() == opening)

        /** Removes and destroys the crashed WebView and recreates the activity (T6.7). */
        override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
            Log.w(profile.appId, "Renderer gone (crashed=${detail.didCrash()}); recreating")
            destroyMainWebView()
            recreate()
            return true
        }
    }

    // ----- Popups (T6.6) -----

    private inner class Popup(private val isDialog: Boolean) {
        val view = WebView(this@SiteActivity).also(session.host.storage::claim)
        private var dialog: Dialog? = null
        private var decided = false
        private var destroyed = false

        /** Returns true when the navigation must not load in the popup. */
        fun onNavigation(url: String): Boolean {
            if (destroyed) return true
            if (decided) return routePopupNavigation(url)
            if (url == "about:blank") return false
            if (session.adBlocker.blocksPopup(url, controller, pageHost)) {
                // T6.20: an ad popup never shows, nor reaches the browser as an external page would.
                decided = true
                destroyLater()
                return true
            }
            decided = true
            val urlClass = controller.classify(url)
            if ((urlClass == UrlClass.INTERNAL || urlClass == UrlClass.OAUTH) && refuses(url)) {
                destroyLater()
                return true
            }
            return when {
                urlClass == UrlClass.EXTERNAL -> {
                    openExternal(url)
                    destroyLater()
                    true
                }
                urlClass == UrlClass.SPECIAL_SCHEME -> {
                    openSpecialScheme(url)
                    destroyLater()
                    true
                }
                urlClass == UrlClass.INTERNAL || urlClass == UrlClass.OAUTH || isDialog -> {
                    show()
                    false
                }
                else -> {
                    destroyLater()
                    true
                }
            }
        }

        /** Catches a first navigation that never reached shouldOverrideUrlLoading. */
        fun onPageStarted(url: String) {
            if (!decided) onNavigation(url)
        }

        private fun routePopupNavigation(url: String): Boolean = when (controller.classify(url)) {
            UrlClass.INTERNAL, UrlClass.OAUTH, UrlClass.PASSTHROUGH -> refuses(url)
            UrlClass.EXTERNAL -> {
                // T6.20: a popup that turns into an ad later (a redirect, a popunder) closes then.
                if (session.adBlocker.blocksPopup(url, controller, pageHost)) dismiss() else openExternal(url)
                true
            }
            UrlClass.SPECIAL_SCHEME -> {
                openSpecialScheme(url)
                true
            }
            UrlClass.BLOCKED -> true
        }

        private fun show() {
            if (dialog != null || isFinishing) return
            dialog = Dialog(this@SiteActivity).apply {
                setContentView(view)
                setOnDismissListener { destroy() }
                show()
                window?.setLayout((root.width * POPUP_FRACTION).toInt(), (root.height * POPUP_FRACTION).toInt())
            }
        }

        /** Called from the popup's own WebView callbacks, so the teardown is posted (T6.6). */
        fun dismiss() {
            root.post {
                val shown = dialog
                if (shown != null && shown.isShowing) shown.dismiss() else destroy()
            }
        }

        private fun destroyLater() {
            view.stopLoading()
            root.post { destroy() }
        }

        fun destroy() {
            if (destroyed) return
            destroyed = true
            pageDownloads.pageGone(view)
            popups -= this
            dialog?.let {
                it.setOnDismissListener(null)
                if (it.isShowing) it.dismiss()
            }
            (view.parent as? ViewGroup)?.removeView(view)
            view.destroy()
        }
    }

    private inner class PopupClient(private val popup: Popup) : WebViewClient() {
        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean =
            request.isForMainFrame && popup.onNavigation(request.url.toString())

        /** Blocks a popup's requests as the main window's, judged against the main page's site (T6.19). */
        override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? =
            session.intercept(request, controller, pageHost)

        override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) {
            pageDownloads.pageGone(view)
            if (url != null) popup.onPageStarted(url)
        }

        override fun onReceivedSslError(view: WebView, handler: SslErrorHandler, error: SslError) =
            answerCertificate(handler, error, isPage = false)

        override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
            popup.dismiss()
            return true
        }
    }

    // ----- Chrome client: popups, permissions, file chooser (T6.4–T6.6) -----

    private inner class AppChromeClient(private val popup: Popup?) : WebChromeClient() {

        /** The main window's loads drive the loading bar (T6.23); a popup's don't. */
        override fun onProgressChanged(view: WebView, newProgress: Int) {
            if (popup != null) return
            if (newProgress < 100) {
                loadingBar.started()
                loadingBar.progress(newProgress)
            } else {
                loadingBar.finished()
            }
        }

        override fun onCreateWindow(view: WebView, isDialog: Boolean, isUserGesture: Boolean, resultMsg: Message): Boolean {
            val transport = resultMsg.obj as? WebView.WebViewTransport ?: return false
            val child = Popup(isDialog)
            applyWebSettings(child.view, resolvedMode)
            configureCookies(child.view)
            child.view.webViewClient = PopupClient(child)
            child.view.webChromeClient = AppChromeClient(child)
            child.view.setDownloadListener { url, _, contentDisposition, mimeType, _ ->
                download(child.view, url, contentDisposition, mimeType)
            }
            pageDownloads.install(child.view)
            shareBridge.install(child.view)
            fileAccess.install(child.view)
            popups += child
            transport.webView = child.view
            resultMsg.sendToTarget()
            return true
        }

        override fun onCloseWindow(window: WebView) {
            popup?.dismiss()
        }

        override fun onPermissionRequest(request: PermissionRequest) {
            if (controller.classify(request.origin.toString()) != UrlClass.INTERNAL) {
                request.deny()
                return
            }
            val allowed = request.resources.filter {
                when (it) {
                    PermissionRequest.RESOURCE_AUDIO_CAPTURE -> profile.allowMicrophone
                    PermissionRequest.RESOURCE_VIDEO_CAPTURE -> profile.allowCamera
                    PermissionRequest.RESOURCE_PROTECTED_MEDIA_ID -> profile.allowProtectedMedia
                    else -> false
                }
            }
            if (allowed.isEmpty()) {
                request.deny()
                return
            }
            val needed = allowed.mapNotNull(::runtimePermissionFor).distinct()
            session.host.shared.asked.clear(needed.filter(::isGranted))
            val missing = needed.filterNot(::isGranted)
            if (missing.isEmpty()) {
                grantPermittedResources(request, allowed)
                return
            }
            pendingPermissionRequest?.deny()
            pendingPermissionRequest = request
            pendingPermissionResources = allowed
            requestForPage(request.origin.host ?: request.origin.toString(), missing, mediaPermissionLauncher::launch) {
                if (pendingPermissionRequest === request) finishMediaRequest()
            }
        }

        override fun onShowCustomView(view: View, callback: CustomViewCallback) {
            enterFullscreen(view, callback)
        }

        override fun onHideCustomView() {
            leaveFullscreen(notifyPage = false)
        }

        override fun onPermissionRequestCanceled(request: PermissionRequest) {
            if (pendingPermissionRequest == request) {
                pendingPermissionRequest = null
                permissionQuestion?.dismiss()
            }
        }

        override fun onGeolocationPermissionsShowPrompt(origin: String, callback: GeolocationPermissions.Callback) {
            if (!profile.allowLocation || controller.classify(origin) != UrlClass.INTERNAL) {
                callback.invoke(origin, false, false)
                return
            }
            session.host.shared.asked.clear(locationPermissions.filter(::isGranted))
            if (hasLocationPermission()) {
                callback.invoke(origin, true, false)
                return
            }
            pendingGeolocation?.let { (previous, previousCallback) -> previousCallback.invoke(previous, false, false) }
            pendingGeolocation = origin to callback
            requestForPage(origin.toUri().host ?: origin, locationPermissions, locationPermissionLauncher::launch) {
                if (pendingGeolocation?.second === callback) finishGeolocation()
            }
        }

        override fun onGeolocationPermissionsHidePrompt() {
            if (pendingGeolocation != null) {
                pendingGeolocation = null
                permissionQuestion?.dismiss()
            }
        }

        override fun onShowFileChooser(
            webView: WebView,
            filePathCallback: ValueCallback<Array<Uri>>,
            fileChooserParams: FileChooserParams,
        ): Boolean {
            fileChooserCallback?.onReceiveValue(null)
            fileChooserCallback = filePathCallback
            pendingChooser = null
            val picker = fileChooserParams.createIntent()
            if (fileChooserParams.mode == FileChooserParams.MODE_OPEN_MULTIPLE) {
                picker.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
            }
            val choice = CaptureChoice.of(fileChooserParams.acceptTypes.orEmpty().toList(), fileChooserParams.isCaptureEnabled)
            // The page asked for the camera: Android's permission comes first when this app holds one.
            if (choice.direct && cameraNeedsPermission()) {
                pendingChooser = { openFileChooser(picker, choice) }
                requestForPage(webView.url?.toUri()?.host.orEmpty(), listOf(Manifest.permission.CAMERA), { cameraPermissionLauncher.launch(it.single()) }) {
                    runPendingChooser()
                }
                return true
            }
            openFileChooser(picker, choice)
            return true
        }
    }

    private fun runtimePermissionFor(resource: String): String? = when (resource) {
        PermissionRequest.RESOURCE_AUDIO_CAPTURE -> Manifest.permission.RECORD_AUDIO
        PermissionRequest.RESOURCE_VIDEO_CAPTURE -> Manifest.permission.CAMERA
        else -> null
    }

    private fun hasLocationPermission(): Boolean =
        isGranted(Manifest.permission.ACCESS_FINE_LOCATION) || isGranted(Manifest.permission.ACCESS_COARSE_LOCATION)

    /** Whether the site may use [permission]: Android gives it to the app, and the app and the user to this site. */
    private fun isGranted(permission: String): Boolean = appHas(permission) && session.mayUse(permission)

    private fun appHas(permission: String) = ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED

    private fun grantPermittedResources(request: PermissionRequest, resources: List<String>) {
        val granted = resources.filter { resource -> runtimePermissionFor(resource)?.let(::isGranted) ?: true }
        if (granted.isEmpty()) request.deny() else request.grant(granted.toTypedArray())
    }

    /** Answers the waiting media request with the resources Android now allows. */
    private fun finishMediaRequest() {
        val request = pendingPermissionRequest ?: return
        pendingPermissionRequest = null
        session.host.shared.asked.clear(pendingPermissionResources.mapNotNull(::runtimePermissionFor).filter(::isGranted))
        grantPermittedResources(request, pendingPermissionResources)
        // T8.5: a call just allowed keeps the microphone or camera when hidden; Android adds the type
        // only while the window shows.
        if (profile.stayConnected) keepConnected()
    }

    /** Answers the waiting location request: precise or approximate, whichever the user allowed. */
    private fun finishGeolocation() {
        val (origin, callback) = pendingGeolocation ?: return
        pendingGeolocation = null
        session.host.shared.asked.clear(locationPermissions.filter(::isGranted))
        callback.invoke(origin, hasLocationPermission(), false)
    }

    // ----- A site on the local network (T6.24) -----

    /** Gets Android's local network permission for the page at [url], which failed without it, then loads it again. */
    private fun askForLocalNetwork(url: Uri) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.CINNAMON_BUN) return
        // Failing again although it is allowed: once more could go on forever, so the page's error stays.
        if (localNetworkReloaded && isGranted(Manifest.permission.ACCESS_LOCAL_NETWORK)) return
        localNetworkUrl = url.toString()
        if (askingForNotifications) return // asked once that is answered
        val permission = Manifest.permission.ACCESS_LOCAL_NETWORK
        requestForPage(url.host.orEmpty(), listOf(permission), { localNetworkPermissionLauncher.launch(it.single()) }, ::finishLocalNetwork)
    }

    /** Android or the user has answered: the page loads again, or a message says why it can't. */
    private fun finishLocalNetwork() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.CINNAMON_BUN) return
        if (isGranted(Manifest.permission.ACCESS_LOCAL_NETWORK)) loadFromLocalNetwork() else showPermissionOff(listOf(Manifest.permission.ACCESS_LOCAL_NETWORK))
    }

    /** Loads the page that failed for want of the permission again, once the app holds it and still shows that page. */
    private fun loadFromLocalNetwork() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.CINNAMON_BUN || !isGranted(Manifest.permission.ACCESS_LOCAL_NETWORK)) return
        val url = localNetworkUrl ?: return
        localNetworkUrl = null
        session.host.shared.asked.clear(listOf(Manifest.permission.ACCESS_LOCAL_NETWORK))
        if (!webViewAlive || webView.url != url) return
        localNetworkReloaded = true
        webView.reload()
    }

    // ----- A certificate WebView can't confirm (T6.25) -----

    /**
     * The address the main window is opening, without its fragment, until a page from there shows. The whole address: a
     * download never shows a page, and what the page there loads afterwards from the same host mustn't count as one.
     * Set on WebView's network thread too.
     */
    @Volatile private var opening: String? = null

    /** The page at [url] shows or didn't open. The next one may be on its way by then, so only that address is done. */
    private fun opened(url: String?) {
        if (url?.toUri()?.withoutFragment() == opening) opening = null
    }

    private fun Uri.withoutFragment() = buildUpon().fragment(null).build().toString()

    /** The question about a certificate, and the load that waits for its answer. */
    private class CertificateQuestion(val dialog: AlertDialog, val handler: SslErrorHandler)

    private var certificateQuestion: CertificateQuestion? = null

    /** Takes the question back without a message: the window opens something else, so its load no longer matters. */
    private fun dropCertificateQuestion() {
        val question = certificateQuestion ?: return
        certificateQuestion = null
        question.dialog.dismiss()
        question.handler.cancel()
    }

    /** A page the main window didn't open for its certificate, and what [message] said so, until another page shows. */
    private class Unopened(val url: String, val message: AppMessage)

    private var unopened: Unopened? = null

    /**
     * Continues with a certificate the user accepted for this site before, asks about one of a private host, and
     * blocks any other. Only the main window's own page ([isPage]) asks or says why it didn't open.
     */
    private fun answerCertificate(handler: SslErrorHandler, error: SslError, isPage: Boolean) {
        val url = error.url.toUri()
        val host = url.host.orEmpty()
        val site = "$host:${if (url.port == -1) HTTPS_PORT else url.port}"
        val fingerprint = error.certificate.x509Certificate?.let { certificate ->
            MessageDigest.getInstance("SHA-256").digest(certificate.encoded).toHexString()
        }
        val answer = CertificateAnswer.of(host, fingerprint, prefs.acceptedCertificate(site))
        if (answer == CertificateAnswer.CONTINUE) return handler.proceed()
        if (!isPage || fingerprint == null || answer == CertificateAnswer.BLOCK) {
            handler.cancel()
            if (isPage) tellUnopened(error.url, getString(R.string.site_certificate_invalid), MessageTone.ERROR)
            return
        }
        val decline = {
            certificateQuestion = null
            handler.cancel()
            tellUnopened(error.url, getString(R.string.site_certificate_declined, host), MessageTone.INFO)
        }
        val explanation = if (answer == CertificateAnswer.ASK_AGAIN) {
            listOf(getString(R.string.site_certificate_explain_changed), getString(R.string.site_certificate_trust))
        } else {
            listOf(getString(R.string.site_certificate_explain), getString(R.string.site_certificate_remembered))
        }
        dropCertificateQuestion()
        val dialog = askOverPage(R.drawable.site_ic_certificate, getString(R.string.site_certificate_title, host), explanation, R.string.site_action_cancel, decline) {
            certificateQuestion = null
            prefs.acceptCertificate(site, fingerprint)
            handler.proceed()
        }
        certificateQuestion = CertificateQuestion(dialog, handler)
    }

    /** Says that the page at [url] didn't open, with a way to try again. */
    private fun tellUnopened(url: String, text: String, tone: MessageTone) {
        opened(url)
        loadingBar.finished()
        pullLayout.isRefreshing = false
        val message = AppMessage(text, tone, R.string.site_action_try_again) { if (webViewAlive) webView.loadUrl(url) }
        unopened = Unopened(url, message)
        tell(message)
    }

    /** Loads the page again, or the one that didn't open where there is none yet. */
    private fun reload() {
        val url = unopened?.url
        if (url != null && webView.copyBackForwardList().size == 0) webView.loadUrl(url) else webView.reload()
    }

    // ----- Android permissions for a page (T6.5, android-permissions-security skill) -----

    /**
     * Gets Android's [missing] permissions for a page on [host], then [finish]es its request. The first
     * time Android asks directly; after one refusal a dialog explains first ("Not now" turns the page
     * down); once Android no longer asks, a message says the permission is off, with Settings. What the app keeps from
     * the site (T1.4) is turned down without a word, and what the user has yet to allow the site is asked before. What they
     * refused it is turned down, with a message that can still allow it.
     * [finish] answers this request only, so a dialog replaced by another request's turns its own down.
     */
    private fun requestForPage(host: String, missing: List<String>, launch: (Array<String>) -> Unit, finish: () -> Unit) {
        missing.filter(session.host::isRefused).takeIf { it.isNotEmpty() }?.let(::showRefused)
        val forSite = missing.filter { session.host.mayUse(it) && session.host.asksFirst(it) }
        if (forSite.isNotEmpty()) {
            val labels = PermissionLabels.of(forSite)
            permissionQuestion = askForSite(forSite, labels.icon, getString(labels.title), getString(labels.wants, host), finish) {
                // Android may have given it to the app already, for another site, and approximate location is enough.
                val left = missing.filterNot { isGranted(it) || it in LOCATION_PERMISSIONS && hasLocationPermission() }
                if (left.isEmpty()) finish() else requestForPage(host, left, launch, finish)
            }
            return
        }
        val plan = PermissionPlan.of(missing, session.host::mayUse, session.host.shared.asked::has, ::shouldShowRequestPermissionRationale)
        if (plan.blocked.isNotEmpty()) showPermissionOff(plan.blocked)
        if (plan.ask.isEmpty()) {
            finish()
            return
        }
        val ask = {
            session.host.shared.asked.mark(plan.ask)
            launch(plan.ask.toTypedArray())
        }
        if (!plan.explainFirst) {
            ask()
            return
        }
        val labels = PermissionLabels.of(plan.ask)
        permissionQuestion = askOverPage(labels.icon, getString(labels.title), listOf(getString(labels.explanation, host, profile.name)), R.string.site_action_not_now, finish, onYes = ask)
    }

    /**
     * Asks whether the site may have [permissions] (T1.4), and goes on with [onAllowed] or [onNo]. Leaving the question
     * without an answer turns this request down, and the next one asks again.
     */
    private fun askForSite(permissions: List<String>, @DrawableRes icon: Int, title: String, explanation: String, onNo: () -> Unit, onAllowed: () -> Unit) = askOverPage(
        icon, title, listOf(explanation), R.string.site_action_dont_allow,
        onNo = {
            if (session.refuse(permissions)) shownAs = shownAs.without(permissions)
            onNo()
        },
        yes = R.string.site_action_allow, onLeft = onNo,
    ) {
        session.host.allow(permissions)
        onAllowed()
    }

    /**
     * Asks [title] over the page, with [explanation] under it in paragraphs. The button [yes] runs [onYes] and the button
     * [no] runs [onNo]; Back, selecting outside and another question taking this one's place run [onLeft].
     */
    private fun askOverPage(
        @DrawableRes icon: Int,
        title: String,
        explanation: List<String>,
        @StringRes no: Int,
        onNo: () -> Unit,
        @StringRes yes: Int = R.string.site_action_continue,
        onLeft: () -> Unit = onNo,
        onYes: () -> Unit,
    ): AlertDialog {
        questionDialog?.cancel()
        val dialog = MaterialAlertDialogBuilder(this)
            .setIcon(icon)
            .setTitle(title)
            .setView(questionBody(explanation))
            .setNegativeButton(no) { _, _ -> onNo() }
            .setPositiveButton(yes) { _, _ -> onYes() }
            .setOnCancelListener { onLeft() }
            .setOnDismissListener { gone -> if (questionDialog === gone) questionDialog = null }
            .show()
        DialogWidth.fit(dialog, resources.configuration)
        // A site's name is part of what is asked, so all of it shows; Material cuts a title off after a line or two.
        dialog.findViewById<TextView>(androidx.appcompat.R.id.alertTitle)?.showAll()
        questionDialog = dialog
        return dialog
    }

    /** [paragraphs] under a question's title, 16 dp apart, which scroll where the window is too short for them. */
    private fun questionBody(paragraphs: List<String>): View = FadingScroll(this).apply {
        addView(LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(OptionRows.dp(context, 24), OptionRows.dp(context, 16), OptionRows.dp(context, 24), 0)
            paragraphs.forEachIndexed { index, paragraph ->
                val text = OptionRows.text(context, paragraph, com.google.android.material.R.attr.textAppearanceBodyMedium, secondary = true)
                addView(text, LinearLayout.LayoutParams(MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { if (index > 0) topMargin = OptionRows.dp(context, 16) })
            }
        })
    }

    private fun TextView.showAll() {
        isSingleLine = false
        maxLines = Int.MAX_VALUE
        ellipsize = null
    }

    /** Says [permissions] are off for this app, once per window each, with a way to its Settings page. */
    private fun showPermissionOff(permissions: List<String>) {
        if (!offShown.addAll(permissions)) return
        tell(AppMessage(getString(PermissionLabels.of(permissions).off), MessageTone.INFO, R.string.site_action_settings) {
            startActivity(session.host.permissionSettings())
        })
    }

    /** Says the user turned [permissions] down for this site, once per window each, and allows them from there (T6.5). The page has its answer by then, so it has to ask again. */
    private fun showRefused(permissions: List<String>) {
        if (!refusedShown.addAll(permissions)) return
        tell(AppMessage(getString(PermissionLabels.of(permissions).off), MessageTone.INFO, R.string.site_action_allow) { session.host.allow(permissions) })
    }

    /** The words and icon for a set of permissions: camera, microphone, both, location, or the local network. */
    private enum class PermissionLabels(
        val title: Int,
        val off: Int,
        val icon: Int,
        val explanation: Int = R.string.site_permission_explain_one,
        /** What the page wants, where the question is about the site and not Android's. */
        val wants: Int = R.string.site_permission_wants_one,
    ) {
        CAMERA(R.string.site_permission_title_camera, R.string.site_permission_off_camera, R.drawable.site_ic_permission_camera),
        MICROPHONE(R.string.site_permission_title_microphone, R.string.site_permission_off_microphone, R.drawable.site_ic_permission_microphone),
        CAMERA_MICROPHONE(
            R.string.site_permission_title_camera_microphone,
            R.string.site_permission_off_camera_microphone,
            R.drawable.site_ic_permission_camera,
            R.string.site_permission_explain_many,
            R.string.site_permission_wants_many,
        ),
        LOCATION(R.string.site_permission_title_location, R.string.site_permission_off_location, R.drawable.site_ic_permission_location),
        LOCAL_NETWORK(
            R.string.site_permission_title_local_network,
            R.string.site_permission_off_local_network,
            R.drawable.site_ic_permission_local_network,
            R.string.site_permission_explain_local_network,
        ),
        ;

        companion object {
            fun of(permissions: List<String>): PermissionLabels {
                val camera = Manifest.permission.CAMERA in permissions
                val microphone = Manifest.permission.RECORD_AUDIO in permissions
                return when {
                    camera && microphone -> CAMERA_MICROPHONE
                    camera -> CAMERA
                    microphone -> MICROPHONE
                    permissions.any { it in LOCATION_PERMISSIONS } -> LOCATION
                    else -> LOCAL_NETWORK
                }
            }
        }
    }

    // ----- Camera for file inputs (T6.4) -----

    /** Opens the file chooser left waiting for the camera permission, once. */
    private fun runPendingChooser() {
        val chooser = pendingChooser ?: return
        pendingChooser = null
        chooser()
    }

    /**
     * The file picker, with the camera beside it when the input takes photos or video and the camera
     * can be used now, or the camera alone for an input with `capture` (T6.4).
     */
    private fun openFileChooser(picker: Intent, choice: CaptureChoice) {
        val camera = if (choice.any && !cameraNeedsPermission()) cameraIntents(choice) else emptyList()
        val intent = when {
            camera.isEmpty() -> picker
            choice.direct && camera.size == 1 -> camera.single()
            choice.direct -> Intent.createChooser(camera.first(), null).putExtra(Intent.EXTRA_INITIAL_INTENTS, camera.drop(1).toTypedArray())
            else -> Intent.createChooser(picker, null).putExtra(Intent.EXTRA_INITIAL_INTENTS, camera.toTypedArray())
        }
        try {
            fileChooserLauncher.launch(intent)
        } catch (_: ActivityNotFoundException) {
            cameraFiles.forEach { (file, _) -> file.delete() }
            cameraFiles = emptyList()
            fileChooserCallback?.onReceiveValue(null)
            fileChooserCallback = null
            fail(R.string.site_link_no_app)
        }
    }

    /**
     * An app that declares the camera permission must hold it to start the camera app; one without it
     * (the web app doesn't use the camera, R7.3) can start it freely, as the camera app takes the photo.
     */
    private fun cameraNeedsPermission(): Boolean {
        return Manifest.permission.CAMERA in declaredPermissions && !appHas(Manifest.permission.CAMERA)
    }

    /** The permissions in the app's manifest, the only ones Android asks the user for. */
    private val declaredPermissions: Set<String> by lazy {
        packageManager.getPackageInfo(packageName, PackageManager.PackageInfoFlags.of(PackageManager.GET_PERMISSIONS.toLong()))
            .requestedPermissions.orEmpty().toSet()
    }

    /** Precise and approximate location, or the one that the app declares. */
    private val locationPermissions: List<String> by lazy { LOCATION_PERMISSIONS.filter { it in declaredPermissions } }

    /**
     * Camera intents that write a full-size photo or video to this app's cache, shared through its
     * FileProvider; files a day old are cleared first, since pages read theirs soon after picking.
     */
    private fun cameraIntents(choice: CaptureChoice): List<Intent> {
        val dir = session.cacheFolder(CAMERA_DIR).apply { mkdirs() }
        val stale = System.currentTimeMillis() - CAMERA_FILE_LIFETIME_MS
        dir.listFiles()?.forEach { if (it.lastModified() < stale) it.delete() }
        val stamp = System.currentTimeMillis()
        val kinds = listOfNotNull(
            if (choice.photo) Triple(MediaStore.ACTION_IMAGE_CAPTURE, "photo-$stamp.jpg", "image/jpeg") else null,
            if (choice.video) Triple(MediaStore.ACTION_VIDEO_CAPTURE, "video-$stamp.mp4", "video/mp4") else null,
        )
        cameraFiles = kinds.map { (_, name, _) ->
            val file = File(dir, name)
            file to session.host.share(file)
        }
        return kinds.zip(cameraFiles).map { (kind, output) ->
            Intent(kind.first)
                .putExtra(MediaStore.EXTRA_OUTPUT, output.second)
                .addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION or Intent.FLAG_GRANT_READ_URI_PERMISSION)
                // The grant travels with clip data, including through the chooser's initial intents.
                .apply { clipData = ClipData.newRawUri(null, output.second) }
        }
    }

    private fun collectUris(data: Intent?): Array<Uri>? {
        if (data == null) return null
        val uris = mutableListOf<Uri>()
        data.clipData?.let { clip ->
            for (i in 0 until clip.itemCount) clip.getItemAt(i).uri?.let(uris::add)
        }
        data.data?.let { if (it !in uris) uris += it }
        return uris.takeIf { it.isNotEmpty() }?.toTypedArray()
    }

    /** Asks for POST_NOTIFICATIONS on a fresh launch when it isn't granted (T7.5) and the site may notify (T1.4). */
    private fun requestNotificationPermissionIfNeeded() {
        val permission = Manifest.permission.POST_NOTIFICATIONS
        when {
            !session.host.mayUse(permission) || isGranted(permission) -> Unit
            session.host.asksFirst(permission) -> askForSite(
                listOf(permission), R.drawable.site_ic_permission_notifications, getString(R.string.site_permission_title_notifications),
                getString(R.string.site_permission_explain_notifications, profile.name), onNo = {}, onAllowed = ::requestNotificationPermissionIfNeeded,
            )
            else -> {
                askingForNotifications = true
                notificationPermissionLauncher.launch(permission)
            }
        }
    }

    // ----- Downloads (T6.3, T6.15) -----

    /**
     * Hands an http(s) download to the system download manager (T6.3) and a file the page made itself
     * (`blob:` or `data:`) to [pageDownloads] (T6.15); other schemes, or a page that can't send the file,
     * get a message.
     */
    private fun download(view: WebView, url: String, contentDisposition: String?, mimeType: String?) {
        if (url.startsWith("blob:") || url.startsWith("data:")) {
            pageDownloads.save(view, url) { sent -> if (!sent) fail(R.string.site_download_unsupported) }
            return
        }
        // Android's own downloader fetches it, so nothing else looks at where it is (T1.4).
        if (!isHttpUrl(url) || !session.mayReach(url.toUri())) {
            fail(R.string.site_download_unsupported)
            return
        }
        enqueueDownload(url, view.settings.userAgentString, contentDisposition, mimeType)
    }

    /**
     * Hands the download to DownloadManager. The page picks the URL and file name, and DownloadManager
     * throws for ones it won't take (IllegalStateException, SecurityException); that is a message, not a crash.
     */
    private fun enqueueDownload(url: String, userAgent: String, contentDisposition: String?, mimeType: String?) {
        val fileName = URLUtil.guessFileName(url, contentDisposition, mimeType)
        try {
            val request = DownloadManager.Request(url.toUri()).apply {
                session.host.storage.cookies.getCookie(url)?.let { addRequestHeader("Cookie", it) }
                addRequestHeader("User-Agent", userAgent)
                if (!mimeType.isNullOrBlank()) setMimeType(mimeType)
                setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, fileName)
                setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
            }
            getSystemService(DownloadManager::class.java).enqueue(request)
            // The system's own notification says it too.
            if (inSight()) tell(AppMessage(getString(R.string.site_download_started, fileName), MessageTone.INFO))
        } catch (_: RuntimeException) {
            tell(AppMessage(getString(R.string.site_download_failed, fileName), MessageTone.ERROR))
        }
    }

    private fun isHttpUrl(url: String): Boolean {
        val scheme = url.toUri().scheme?.lowercase()
        return scheme == "http" || scheme == "https"
    }

    // ----- Context menu (T5.5) -----

    /** The context menu now showing (T5.5), to close with the activity. */
    private var contextPopup: PopupWindow? = null

    /** The menu key is opening the menu (T5.5), so Hide element starts from the element in focus (T5.10). */
    private var menuFromKey = false

    /** Hide element (T5.10) and the stylesheet of what the user hid (T6.20). */
    private lateinit var elementHider: ElementHider

    /**
     * Shows the app's context menu (T5.5) for what is at [x], [y] in the WebView (a link, an image), or false
     * when the page has the press first: text selection and the site's own menu. [awaitPressMenu] follows it.
     */
    private fun showContextMenu(x: Float, y: Float): Boolean {
        val result = webView.hitTestResult
        val hit = when (result.type) {
            WebView.HitTestResult.SRC_ANCHOR_TYPE -> HitType.ANCHOR
            WebView.HitTestResult.SRC_IMAGE_ANCHOR_TYPE -> HitType.IMAGE_ANCHOR
            WebView.HitTestResult.IMAGE_TYPE -> HitType.IMAGE
            else -> HitType.OTHER
        }
        val fromKey = menuFromKey
        if (hit == HitType.OTHER) {
            awaitPressMenu(x, y, fromKey)
            return false
        }
        showMenu(x, y, hit, result.extra, fromKey)
        return true
    }

    /** Shows the menu for a press nothing else has shown a menu for; see [awaitPressMenu]. */
    private var pressMenu: Runnable? = null

    /** A press on the page, as the page saw it ([PressMenuBridge]). What Android or the site has the menu for is left to it. */
    private fun onPagePress(press: PressMenuBridge.Press, x: Float, y: Float) {
        pressMenu?.let(webView::removeCallbacks)
        when (press) {
            PressMenuBridge.Press.APP -> showPlainMenu(x, y, fromKey = false)
            PressMenuBridge.Press.TEXT -> awaitPressMenu(x, y, fromKey = false)
            PressMenuBridge.Press.SELECTION, PressMenuBridge.Press.SITE -> Unit
        }
    }

    /**
     * Shows the menu for a press at [x], [y] unless another has it by then (T5.5): Android's text menu opens once
     * the finger lifts, and [onPagePress] answers for the page. A press in a frame or on another site's page
     * gets no such answer, so this is what shows its menu.
     */
    private fun awaitPressMenu(x: Float, y: Float, fromKey: Boolean) {
        pressMenu?.let(webView::removeCallbacks)
        pressMenu = Runnable { if (webView.pressed) awaitPressMenu(x, y, fromKey) else showPlainMenu(x, y, fromKey) }
            .also { webView.postDelayed(it, PRESS_MENU_WAIT_MS) }
    }

    /** Shows the menu of a press on neither a link nor an image (T5.5), unless a menu is open already. */
    private fun showPlainMenu(x: Float, y: Float, fromKey: Boolean) {
        if (!webViewAlive || webView.textMenuOpen || contextPopup?.isShowing == true || isFinishing) return
        showMenu(x, y, HitType.OTHER, null, fromKey)
    }

    /** The menu at [x], [y] for the [hit] there and its [extra] (T5.5), as the user arranged it (T5.13). */
    private fun showMenu(x: Float, y: Float, hit: HitType, extra: String?, fromKey: Boolean) {
        val layout = profile.menu
        val page = DesktopSessionController.PageNow(webView.canGoBack(), webView.canGoForward(), pageLink() != null)
        fun perform(action: MenuAction) = performMenuAction(action, hit, extra, x, y, fromKey)
        fun button(action: MenuAction, enabled: Boolean = true) = ContextMenuPopup.Button(action.icon, getString(action.label), enabled) { perform(action) }
        fun lines(entries: List<MenuEntry>): List<ContextMenuPopup.Line> = entries.mapNotNull { entry ->
            val action = entry.action
            when {
                entry.isSeparator -> ContextMenuPopup.Separator
                entry.isSubmenu -> ContextMenuPopup.Submenu(R.drawable.site_ic_menu_submenu.takeIf { layout.icons }, entry.name, lines(entry.items))
                action == null -> null
                action == MenuAction.NAVIGATION ->
                    ContextMenuPopup.Buttons(layout.widgets, listOf(button(MenuAction.BACK, page.back), button(MenuAction.FORWARD, page.forward), button(MenuAction.RELOAD)))
                action == MenuAction.ZOOM -> ContextMenuPopup.Zoom(layout.widgets, controller::zoom) { zoom(it) }
                else -> ContextMenuPopup.Item(action.icon.takeIf { layout.icons }, getString(action.label)) { perform(action) }
            }
        }
        contextPopup?.dismiss()
        contextPopup = ContextMenuPopup.show(webView, x, y, lines(controller.contextMenu(hit, layout, page)), themed = this)
    }

    /** The page's own link, or null for one that is no use elsewhere, such as a blank page's. */
    private fun pageLink(): String? = webView.url?.takeIf { it.startsWith("https://") || it.startsWith("http://") }

    private fun copyLink(url: String) = getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText(getString(R.string.site_menu_copy_link), url))

    /** [x], [y] is where the menu opened, for Hide element (T5.10); [fromKey] when the menu key opened it. */
    private fun performMenuAction(action: MenuAction, hit: HitType, extra: String?, x: Float, y: Float, fromKey: Boolean) {
        when (action) {
            MenuAction.COPY_LINK -> withLinkUrl(hit, extra, ::copyLink)
            MenuAction.OPEN_LINK -> withLinkUrl(hit, extra, ::openExternal)
            MenuAction.SAVE_IMAGE ->
                if (extra != null) download(webView, extra, null, null) else fail(R.string.site_download_unsupported)
            MenuAction.APP_OPTIONS -> showAppOptions()
            MenuAction.HIDE_ELEMENT -> {
                optionsHintSeen()
                elementHider.start(x, y, fromKey)
            }
            MenuAction.BACK -> webView.goBack()
            MenuAction.FORWARD -> webView.goForward()
            MenuAction.RELOAD -> reload()
            MenuAction.COPY_PAGE_LINK -> pageLink()?.let(::copyLink)
            MenuAction.SHARE_PAGE -> pageLink()?.let { ShareBridge.openSheet(this, it, webView.title.orEmpty()) }
            MenuAction.PRINT -> printPage()
            // Their buttons do the rest.
            MenuAction.NAVIGATION, MenuAction.ZOOM -> Unit
        }
    }

    /** Anchor links come from the hit test; image links need the anchor href, not the image URL. */
    private fun withLinkUrl(hit: HitType, extra: String?, block: (String) -> Unit) {
        if (hit == HitType.ANCHOR) {
            extra?.takeIf { it.isNotEmpty() }?.let(block)
            return
        }
        val handler = Handler(Looper.getMainLooper()) { message ->
            message.data.getString("url")?.takeIf { it.isNotEmpty() }?.let(block)
            true
        }
        webView.requestFocusNodeHref(handler.obtainMessage())
    }

    // ----- Keyboard (T5.3, T5.4) -----

    /** Keys reach the page unchanged unless they are the app's own shortcuts (T5.3); Esc first leaves full-screen video. */
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        // Esc leaves full-screen video (Tier 2 Keyboard_Exit), and so does a Back key: it arrives here as a
        // key event, not through the back callbacks, and WebView's full-screen view would swallow it
        // (docs/BUILD_NOTES.md "Back in full screen").
        if (fullscreenView != null && (event.keyCode == KeyEvent.KEYCODE_ESCAPE || event.keyCode == KeyEvent.KEYCODE_BACK)) {
            if (event.action == KeyEvent.ACTION_UP) leaveFullscreen(notifyPage = true)
            return true
        }
        // T5.10: while Hide element's bar shows, its keys are the bar's.
        if (::elementHider.isInitialized && elementHider.onKey(event)) return true
        // T6.23: Esc stops a load in progress, as in a desktop browser; otherwise it goes to the page. Its
        // release is kept from the page too, which never saw the press.
        if (event.keyCode == KeyEvent.KEYCODE_ESCAPE) {
            if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0 && ::loadingBar.isInitialized && loadingBar.isShowing) {
                escStoppedLoad = true
                webView.stopLoading()
                loadingBar.finished()
                return true
            }
            if (event.action == KeyEvent.ACTION_UP && escStoppedLoad) {
                escStoppedLoad = false
                return true
            }
        }
        // T5.5: the menu key and Shift+F10 open the context menu for the link or image in focus; with
        // nothing there the page has the key first.
        if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0 &&
            (event.keyCode == KeyEvent.KEYCODE_MENU || (event.keyCode == KeyEvent.KEYCODE_F10 && event.isShiftPressed))
        ) {
            menuFromKey = true
            val shown = webView.showContextMenu(webView.width / 2f, webView.height / 3f)
            menuFromKey = false
            if (shown) return true
        }
        if (event.action == KeyEvent.ACTION_DOWN) {
            val action = controller.resolveKey(KeyEvent.keyCodeToString(event.keyCode), modifiersOf(event), event.repeatCount)
            if (action != KeyAction.NONE) {
                performKeyAction(action)
                return true
            }
        }
        return super.dispatchKeyEvent(event)
    }

    /** Zooms out (-1), back to 100 % (0) or in (1) and applies it (T5.7); returns the new zoom. */
    private fun zoom(direction: Int): Int {
        val zoom = when {
            direction < 0 -> controller.zoomOut()
            direction > 0 -> controller.zoomIn()
            else -> controller.resetZoom()
        }
        zoomChanged()
        return zoom
    }

    /** Whether a zoom is being laid out (T5.7), until [settleScale] finds the page at its width. */
    private var zoomLayingOut = false

    /**
     * Applies the controller's zoom to the page showing (T5.7), one change at a time: WebView drops a
     * scale set while the page is still laying out the one before (docs/BUILD_NOTES.md, "WebView drops a
     * scale set too early"), so a change that comes meanwhile waits for [settleScale].
     */
    private fun zoomChanged() {
        if (zoomLayingOut) return
        zoomLayingOut = true
        applyZoom(webView)
        settleScale(webView, controller.zoom)
    }

    /**
     * Waits, up to [tries] times 50 ms, for the page to lay out at [zoom]'s width, then brings its visual
     * scale to [zoom] (T5.7): a page that was reloaded keeps the scale it had, so a zoom out would
     * otherwise leave it magnified, and a zoom change also ends a pinch zoom. A zoom the page never lays
     * out is set once more; a page wider than the window never reaches the width and gets the scale when
     * the tries run out. Then a zoom that came meanwhile is applied.
     */
    private fun settleScale(webView: WebView, zoom: Int, tries: Int = 20, again: Boolean = true) {
        if (!webViewAlive) return
        if (webView.settings.useWideViewPort) return zoomSettled(zoom)
        webView.evaluateJavascript("innerWidth + ',' + visualViewport.scale") { answer ->
            if (!webViewAlive) return@evaluateJavascript
            val values = answer.trim('"').split(',').map { it.toFloatOrNull() ?: 0f }
            val width = values.getOrElse(0) { 0f }
            val scale = values.getOrElse(1) { 0f }
            val target = zoom / 100f
            val laidOut = abs(width - webView.width / resources.displayMetrics.density / target) <= 2f
            when {
                !laidOut && tries > 0 -> webView.postDelayed({ settleScale(webView, zoom, tries - 1, again) }, 50)
                !laidOut && again -> {
                    webView.setInitialScale(0)
                    applyZoom(webView)
                    webView.postDelayed({ settleScale(webView, zoom, again = false) }, 50)
                }
                else -> {
                    if (scale > 0f && abs(scale / target - 1f) > 0.01f) webView.zoomBy(target / scale)
                    zoomSettled(zoom)
                }
            }
        }
    }

    /** [zoom] is laid out: a later change waiting for it goes next. */
    private fun zoomSettled(zoom: Int) {
        zoomLayingOut = false
        if (controller.zoom != zoom) zoomChanged()
    }

    private fun performKeyAction(action: KeyAction) {
        when (action) {
            KeyAction.RELOAD -> reload()
            KeyAction.ZOOM_IN -> zoom(1)
            KeyAction.ZOOM_OUT -> zoom(-1)
            KeyAction.ZOOM_RESET -> zoom(0)
            // T4.5: another window in its own task; the manifest's launch mode allows several.
            KeyAction.NEW_WINDOW -> startActivity(session.host.windowIntent(another = true))
            KeyAction.PRINT -> printPage()
            KeyAction.APP_OPTIONS -> showAppOptions()
            KeyAction.NONE -> Unit
        }
    }

    /** Ctrl+P: the system print dialog for the page, which can also save it as a PDF (T6.14; desktop Printing_Support). */
    private fun printPage() {
        val name = webView.title?.takeIf(String::isNotBlank) ?: profile.name
        getSystemService(PrintManager::class.java).print(name, webView.createPrintDocumentAdapter(name), PrintAttributes.Builder().build())
    }

    /**
     * Shows the page's full-screen element over the whole window with the system bars hidden (T6.13).
     * A desktop or split-screen window first asks to become full screen itself, so the video isn't
     * confined to the window (desktop Request_Fullscreen_Mode).
     */
    private fun enterFullscreen(view: View, callback: WebChromeClient.CustomViewCallback) {
        if (fullscreenView != null) {
            callback.onCustomViewHidden()
            return
        }
        fullscreenView = view
        fullscreenCallback = callback
        view.setBackgroundColor(android.graphics.Color.BLACK)
        (window.decorView as ViewGroup).addView(view, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        WindowInsetsControllerCompat(window, view).apply {
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            hide(WindowInsetsCompat.Type.systemBars())
        }
        if (isInMultiWindowMode) {
            requestFullscreenMode(FULLSCREEN_MODE_REQUEST_ENTER, null)
            requestedFullscreenMode = true
        }
        onBackInvokedDispatcher.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_OVERLAY, fullscreenBackCallback)
    }

    /** Restores the window; [notifyPage] when the user (Back, Esc) rather than the page ended full screen. */
    private fun leaveFullscreen(notifyPage: Boolean) {
        val view = fullscreenView ?: return
        val callback = fullscreenCallback
        fullscreenView = null
        fullscreenCallback = null
        onBackInvokedDispatcher.unregisterOnBackInvokedCallback(fullscreenBackCallback)
        (window.decorView as ViewGroup).removeView(view)
        WindowInsetsControllerCompat(window, root).show(WindowInsetsCompat.Type.systemBars())
        if (requestedFullscreenMode) {
            requestedFullscreenMode = false
            requestFullscreenMode(FULLSCREEN_MODE_REQUEST_EXIT, null)
        }
        if (notifyPage) callback?.onCustomViewHidden()
        webView.takeFocusBack()
    }

    private fun modifiersOf(event: KeyEvent): Set<Modifier> = buildSet {
        if (event.isCtrlPressed) add(Modifier.CTRL)
        if (event.isShiftPressed) add(Modifier.SHIFT)
        if (event.isAltPressed) add(Modifier.ALT)
        if (event.isMetaPressed) add(Modifier.META)
    }

    /** The Keyboard Shortcuts Helper's two groups: the site's shortcuts and Window (T5.4). */
    override fun onProvideKeyboardShortcuts(data: MutableList<KeyboardShortcutGroup>, menu: Menu?, deviceId: Int) {
        super.onProvideKeyboardShortcuts(data, menu, deviceId)
        val appShortcuts = profile.appShortcuts.map {
            KeyboardShortcutInfo(it.label, KeyEvent.keyCodeFromString(it.keyName), metaStateOf(it.modifiers))
        }
        data += KeyboardShortcutGroup(profile.name, appShortcuts)
        data += KeyboardShortcutGroup(
            getString(R.string.site_shortcut_group_window),
            listOf(
                KeyboardShortcutInfo(getString(R.string.site_shortcut_reload), KeyEvent.KEYCODE_R, KeyEvent.META_CTRL_ON),
                KeyboardShortcutInfo(getString(R.string.site_shortcut_stop_loading), KeyEvent.KEYCODE_ESCAPE, 0),
                KeyboardShortcutInfo(getString(R.string.site_shortcut_zoom_in), KeyEvent.KEYCODE_EQUALS, KeyEvent.META_CTRL_ON),
                KeyboardShortcutInfo(getString(R.string.site_shortcut_zoom_out), KeyEvent.KEYCODE_MINUS, KeyEvent.META_CTRL_ON),
                KeyboardShortcutInfo(getString(R.string.site_shortcut_zoom_reset), KeyEvent.KEYCODE_0, KeyEvent.META_CTRL_ON),
                KeyboardShortcutInfo(getString(R.string.site_shortcut_print), KeyEvent.KEYCODE_P, KeyEvent.META_CTRL_ON),
                KeyboardShortcutInfo(getString(R.string.site_app_options), KeyEvent.KEYCODE_COMMA, KeyEvent.META_CTRL_ON),
                KeyboardShortcutInfo(getString(R.string.site_context_menu_title), KeyEvent.KEYCODE_F10, KeyEvent.META_SHIFT_ON),
            ) + newWindowShortcutInfo(),
        )
    }

    private fun newWindowShortcutInfo(): List<KeyboardShortcutInfo> {
        val shortcut = profile.newWindowShortcutSpec ?: return emptyList()
        if (!profile.enableMultiWindow) return emptyList()
        return listOf(
            KeyboardShortcutInfo(
                getString(R.string.site_shortcut_new_window),
                KeyEvent.keyCodeFromString(shortcut.keyName),
                metaStateOf(shortcut.modifiers),
            ),
        )
    }

    private fun metaStateOf(modifiers: Set<Modifier>): Int = modifiers.fold(0) { state, modifier ->
        state or when (modifier) {
            Modifier.CTRL -> KeyEvent.META_CTRL_ON
            Modifier.SHIFT -> KeyEvent.META_SHIFT_ON
            Modifier.ALT -> KeyEvent.META_ALT_ON
            Modifier.META -> KeyEvent.META_META_ON
        }
    }

    // ----- App options (T5.8) and the desktop/mobile toggle (T6.11) -----

    private val uaToggleEnabled: Boolean
        get() = profile.uaUserToggle && profile.uaFeaturesActive

    /** App options (T5.8) while it shows. */
    private var optionsPanel: AppOptionsPanel? = null

    /** The host of the main page, for ad blocking's `$domain=` rules (T6.19); read on WebView's network thread. */
    @Volatile
    private var pageHost: String = ""

    /**
     * Puts service workers' requests through the same filter (T6.19); they have no page, so the start
     * address's host stands in for it. The site has one filter for all of its windows, set by the one that opened last.
     */
    private fun watchServiceWorkers() {
        // By value: WebView keeps the client after the window closed, and it must not keep the window.
        val site = session
        val classifier = controller
        site.host.storage.serviceWorkers.setServiceWorkerClient(object : ServiceWorkerClient() {
            override fun shouldInterceptRequest(request: WebResourceRequest): WebResourceResponse? =
                site.intercept(request, classifier, site.startHost)
        })
    }

    /** Whether onStop paused the page (T8.4), so onStart resumes only what it paused. */
    private var pausedWhileHidden = false

    /** The window was hidden since the last onStart, so the page gets the wake events when it shows (T8.4). */
    private var hiddenSinceStop = false
    private lateinit var settingsLink: SettingsLink

    /** What App options changed, sent to Shrimpl once it closes (T5.8) or opens a page there. */
    private var unsent = LiveChanges()

    /** Whether the Shrimpl that built this app is installed (T5.8); taken to be until the first answer. */
    private var shrimplInstalled = true

    private lateinit var appOptions: AppOptions

    /** Opens App options (T5.8) with the options this app has, replacing one already open. */
    protected fun showAppOptions() {
        optionsPanel?.dismiss()
        optionsHintSeen()
        val panel = AppOptionsPanel(this, appOptions) { closed ->
            if (optionsPanel === closed) optionsPanel = null
            sendOptionChanges()
            if (inSight()) tellUntold()
        }
        optionsPanel = panel
        panel.show()
    }

    /** What App options reads from this window and does to it. */
    private inner class OptionsHost : AppOptions.App {
        override val profile: Profile get() = this@SiteActivity.profile
        override val offersSiteLayout: Boolean get() = uaToggleEnabled
        override val siteLayout: UaMode get() = resolvedMode
        override val zoom: Int get() = controller.zoom
        override val pullsToRefresh: Boolean get() = profile.pullToRefreshOn(hasFinePointer(this@SiteActivity))
        override val shrimplInstalled: Boolean get() = this@SiteActivity.shrimplInstalled

        override fun zoomBy(direction: Int) {
            this@SiteActivity.zoom(direction)
        }

        override fun change(changes: LiveChanges) {
            unsent += changes
            changeLiveSettings(changes)
        }

        override fun openShrimpl() {
            // What Shrimpl shows has the settings as they are here.
            sendOptionChanges()
            settingsLink.editScreen { screen ->
                if (!isDestroyed && !openScreen(screen)) tell(AppMessage(getString(R.string.site_option_all_settings_failed), MessageTone.ERROR))
            }
        }
    }

    /** Opens the page Shrimpl made for this app (docs/SHRIMPL_SPEC.md R11.11), over this window; false when it can't. */
    private fun openScreen(screen: PendingIntent?): Boolean {
        if (screen == null) return false
        val options = ActivityOptions.makeBasic()
            .setPendingIntentBackgroundActivityStartMode(ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOW_IF_VISIBLE)
        return try {
            startIntentSender(screen.intentSender, null, 0, 0, 0, options.toBundle())
            true
        } catch (e: IntentSender.SendIntentException) {
            Log.w(profile.appId, "Shrimpl's page can't open: ${e.message}")
            false
        }
    }

    /**
     * Makes [changes] to the live settings here (T5.8): applied to the page showing, and kept in this build until
     * Shrimpl answers.
     */
    private fun changeLiveSettings(changes: LiveChanges) {
        val before = profile
        prefs.liveChoices += changes
        session.takeSettings(LiveSettings.of(changes.applyTo(before)))
        val lists = profile.adBlocking != before.adBlocking || profile.hideAppBanners != before.hideAppBanners
        if (lists) session.adBlocker.start()
        applyLiveSettings(before)
        // Requests the page already made stay, as does a banner already showing; reloading shows the
        // page as the new lists load it.
        if (lists) webView.reload()
    }

    // ----- Hidden elements (T5.10, T5.11) -----

    /** Hide element hid [element] (T5.10): it stays hidden, and Undo shows it again. */
    private fun onElementHidden(element: HiddenElement) {
        val before = profile.hiddenElements
        val after = HiddenElements.add(before, element)
        if (after == before) return
        changeHiddenElements(after)
        tell(AppMessage(getString(R.string.site_hide_done), MessageTone.SUCCESS, R.string.site_action_undo) { changeHiddenElements(before) })
    }

    /**
     * Makes [list] what is hidden (T5.10), and sends it to Shrimpl at once, so the edit page and a rebuild
     * keep it (docs/SHRIMPL_SPEC.md R11.9).
     */
    private fun changeHiddenElements(list: List<HiddenElement>) {
        val changes = LiveChanges(hiddenElements = list)
        changeLiveSettings(changes)
        settingsLink.send(changes)
        optionsPanel?.refresh()
    }

    // ----- App options hint (T5.8) -----

    /** The hint, once offered in this window. */
    private var optionsHint: AppMessage? = null

    /**
     * Shows the App options hint once per app, after its first page loads: a message that stays until Dismiss, App
     * options opened another way, or Hide element, whose bar needs the bottom. Other messages take its place meanwhile.
     */
    private fun offerOptionsHint() {
        if (optionsHint != null || prefs.optionsHintSeen || isFinishing || isDestroyed) return
        optionsHint = AppMessage(getString(R.string.site_options_hint), MessageTone.INFO, stays = true, onAction = ::optionsHintSeen).also(messages::stand)
        messageLayer.bringToFront()
    }

    /** The hint was dealt with: it goes, and never shows again in this app. */
    private fun optionsHintSeen() {
        if (!prefs.optionsHintSeen) prefs.optionsHintSeen = true
        if (optionsHint != null) messages.stand(null)
    }

    /** Messages over the page (T3.5). */
    private val messages by lazy {
        MessageHost(this).also { host ->
            val params = FrameLayout.LayoutParams(MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL)
            val margin = OptionRows.dp(this, MessageHost.MARGIN_DP)
            params.setMargins(margin, margin, margin, margin)
            messageLayer.addView(host.view, params)
            root.addView(messageLayer, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        }
    }

    /** As large as the window, as a message swiped away reaches out of its place, and [root] clips what does. */
    private val messageLayer by lazy { FrameLayout(this).apply { clipChildren = false } }

    private fun inSight() = lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)

    /**
     * What there was to [tell] while the window was hidden or App options covered it, the last if there was more: one
     * shows at a time (T3.5).
     */
    private var untold: AppMessage? = null

    /** Shows [message] over the bottom of the page, or keeps it until the page is in sight: it would go before anyone saw it. */
    fun tell(message: AppMessage) {
        if (!inSight() || optionsPanel != null) {
            untold = message
            return
        }
        show(message)
    }

    private fun show(message: AppMessage) {
        messages.show(message)
        messageLayer.bringToFront()
    }

    /** Shows what waited, once the page is in sight. [inSight] can't be asked: it is still false while the window starts. */
    private fun tellUntold() {
        val message = untold ?: return
        if (optionsPanel != null) return
        untold = null
        show(message)
    }

    /** Takes [message] back wherever it is: over the page, or waiting for it to be in sight. */
    private fun takeBack(message: AppMessage) {
        if (untold === message) untold = null
        messages.withdraw(message)
    }

    /**
     * Sends App options' changes to Shrimpl when it closes in any way (its close button, Back, a tap
     * outside, the activity ending), when the app leaves the screen and before it opens a page there, so the edit page never misses a
     * change that already applies here.
     */
    private fun sendOptionChanges() {
        if (unsent == LiveChanges()) return
        settingsLink.send(unsent)
        unsent = LiveChanges()
    }

    /**
     * Takes the live settings Shrimpl has now (T5.9). They already hold what App options chose
     * (docs/SHRIMPL_SPEC.md R11.9), so its own choices give way to them, except any not sent yet. What a window can't
     * change while it is open, such as the site's name or address, it opens again for.
     */
    private fun applyAnswer(answer: SettingsLink.Answer) {
        if (!webViewAlive) return
        val before = profile
        val site = answer.site ?: before
        session.takeSettings(LiveSettings.of(unsent.applyTo(answer.settings.applyTo(site))), site)
        // The build has what it was made with, and Shrimpl may be gone the next time. A site that comes with the answer is kept there.
        prefs.liveChoices = if (answer.site == null) LiveChanges.between(session.built, profile) else unsent
        // Another window of the site may have taken them first, so not compared with what the site was just now.
        if (LiveSettings.of(profile).applyTo(shownAs) != profile) return recreate()
        applyLiveSettings(before)
        session.adBlocker.update(answer.copyLists)
        optionsPanel?.refresh()
    }

    /**
     * Applies to the page showing the live settings that changed since [before], but not the block lists, which the
     * caller loads.
     */
    private fun applyLiveSettings(before: Profile) {
        val now = profile
        if (now.hiddenElements != before.hiddenElements) elementHider.installRules(now.hiddenElements)
        if (now.pauseOnPowerSave != before.pauseOnPowerSave || now.pauseWhenScreenOff != before.pauseWhenScreenOff) {
            controller.pauseOnPowerSave(now.pauseOnPowerSave)
            controller.runWithScreenOff(now.sessionConfig().runWithScreenOff)
            workspaceMonitor.isWorkspaceAwake(this)
        }
        if (now.headerMode != before.headerMode || now.headerColor != before.headerColor) applyHeaderColors()
        if (now.darkMode != before.darkMode) applyDarkMode(reload = true)
        val mode = controller.resolveUa(now.userAgentMode, isLargeOrPc, prefs.userChoice, prefs.learnedDesktop, now.userAgentOverride).mode
        switchSite(mode)
    }

    /** Shows the site dark or light for the profile's Dark mode (T6.21); the app's own theme stays the device's. */
    private fun applyDarkMode(reload: Boolean) {
        darkTheme.apply(reload)
    }

    /** Shows the site as [mode] asks, reloading the start URL when that changes the layout (T6.11). */
    private fun switchSite(mode: UaMode) {
        if (mode == resolvedMode) return
        resolvedMode = mode
        applyWebSettings(webView, mode)
        storeWindowArmed = true
        webView.loadUrl(profile.startUrl)
    }

    // ----- Power and visibility (T8.3) -----

    /** Pauses the page and its timers while the workspace sleeps, and resumes them on wake (T8.3). */
    private fun onWakeEvent(event: WakeEvent) {
        if (!webViewAlive) return
        when (event) {
            WakeEvent.SLEEP -> {
                flushCookies()
                webView.setWorkspaceAwake(false)
                webView.onPause()
                session.host.shared.timers.set(webView, awake = false)
            }
            WakeEvent.WAKE -> {
                webView.setWorkspaceAwake(true)
                webView.onResume()
                session.host.shared.timers.set(webView, awake = true)
                webView.evaluateJavascript(WAKE_SCRIPT, null)
            }
            WakeEvent.NONE -> Unit
        }
    }

    /**
     * Writes cookies to disk on [cookieWriter] (T6.2), since `flush()` blocks its caller on file I/O
     * (anr-audit-and-fix skill).
     */
    private fun flushCookies() {
        val cookies = session.host.storage.cookies
        cookieWriter.execute { cookies.flush() }
    }

    /** The system font size as a percentage (1.3 is 130). */
    private fun fontScalePercent(): Int = (resources.configuration.fontScale * 100).roundToInt()

    /** Says that something couldn't be done. */
    private fun fail(@StringRes message: Int) = tell(AppMessage(getString(message), MessageTone.ERROR))

    private companion object {
        /** How WebView names a load Android stopped for want of the local network permission (docs/BUILD_NOTES.md). */
        const val LOCAL_NETWORK_ERROR = "ERR_LOCAL_NETWORK_PERMISSION_MISSING"
        const val HTTPS_PORT = 443
        const val REFUSED_AGAIN_MS = 5_000L

        /** Where camera photos and videos for file inputs go, in the cache (res/xml/shared_files.xml). */
        const val CAMERA_DIR = "camera"
        const val CAMERA_FILE_LIFETIME_MS = 24 * 60 * 60 * 1000L

        const val MATCH_PARENT = ViewGroup.LayoutParams.MATCH_PARENT
        const val TRANSPARENT = android.graphics.Color.TRANSPARENT
        const val BAR_FADE_MS = 250L
        /** The page color the loading bar (T6.23) assumes before the page's own is known. */
        const val PAGE_LIGHT = 0xFFFFFF
        const val PAGE_DARK = 0x121212
        const val STATE_WEBVIEW = "webview_state"
        const val EXTRA_BROWSER_FALLBACK_URL = "browser_fallback_url"
        const val URI_GRANT_FLAGS = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION or
            Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION or Intent.FLAG_GRANT_PREFIX_URI_PERMISSION

        /** One background thread for cookie writes, shared by every window. */
        val cookieWriter: ExecutorService = Executors.newSingleThreadExecutor()
        const val STORE_REDIRECT_WINDOW_MS = 10_000L
        const val POPUP_FRACTION = 0.9f

        /** How long another menu has to open before the app shows its own (T5.5); longer than the page takes to answer. */
        const val PRESS_MENU_WAIT_MS = 600L

        /** Replaces the WebView brand with Chrome so Client Hints match the desktop user agent (T6.1). */
        private fun desktopBrands(brands: List<UserAgentMetadata.BrandVersion>): List<UserAgentMetadata.BrandVersion> =
            brands.map { entry ->
                if (entry.brand == WEBVIEW_BRAND) {
                    UserAgentMetadata.BrandVersion.Builder(entry).setBrand(CHROME_BRAND).build()
                } else {
                    entry
                }
            }

        const val WEBVIEW_BRAND = "Android WebView"
        const val CHROME_BRAND = "Google Chrome"

        const val WAKE_SCRIPT =
            "window.dispatchEvent(new Event('online'));window.dispatchEvent(new Event('focus'));"
    }
}
