package com.valghora.shrimpl.webapp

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
import android.provider.Settings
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
import android.view.WindowInsetsController
import android.webkit.CookieManager
import android.webkit.GeolocationPermissions
import android.webkit.PermissionRequest
import android.webkit.RenderProcessGoneDetail
import android.webkit.ServiceWorkerClient
import android.webkit.ServiceWorkerController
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
import androidx.core.content.FileProvider
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import androidx.core.graphics.toColorInt
import androidx.core.net.toUri
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.webkit.ScriptHandler
import androidx.webkit.UserAgentMetadata
import androidx.webkit.WebSettingsCompat
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import com.google.android.material.color.DynamicColors
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.valghora.shrimpl.core.AppOption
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
import com.valghora.shrimpl.core.profile.Profile
import com.valghora.shrimpl.core.profile.allowedOriginRules
import com.valghora.shrimpl.core.profile.newWindowShortcutSpec
import com.valghora.shrimpl.core.profile.sessionConfig
import com.valghora.shrimpl.core.profile.uaFeaturesActive
import com.valghora.shrimpl.core.records.LiveChanges
import com.valghora.shrimpl.core.records.LiveSettings
import com.valghora.shrimpl.core.records.RebuildChanges
import com.valghora.shrimpl.core.records.SettingsBackup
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
 * The web app's one activity (docs/TEMPLATE_SPEC.md T3.1): a root FrameLayout built in code, holding one
 * [DesktopWebView], edge to edge (T3.2), with no action bar or XML layout.
 */
class MainActivity : AppCompatActivity() {

    private lateinit var prefs: SessionPrefs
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

    /** Backing up and restoring this app's settings (T5.14), and the files they are in. */
    private lateinit var backups: AppBackups

    private val saveBackupLauncher = registerForActivityResult(ActivityResultContracts.CreateDocument(SettingsBackup.MIME_TYPE)) { uri ->
        if (uri == null) return@registerForActivityResult
        val saving = backups.saving()
        withFile({ saving.write { contentResolver.openOutputStream(uri, "wt") } }, backups::saved)
    }

    private val openBackupLauncher = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) withFile({ AppBackups.read { contentResolver.openInputStream(uri) } }, backups::opened)
    }

    /**
     * Runs [work] with a file on a thread of its own, then hands what it returned to [done] here, unless the window
     * has closed.
     */
    private fun <T> withFile(work: () -> T, done: (T) -> Unit) = thread(name = "backup") {
        val result = work()
        runOnUiThread { if (!isDestroyed) done(result) }
    }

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
        prefs = SessionPrefs(this)
        // T5.7: page text starts at the system font size (accessibility skill), not a fixed 100 %.
        controller = DesktopSessionController(prefs, prefs, WebApp.profile.sessionConfig(), fontScalePercent(), optionStore = prefs)
        // T5.8: a new build carries the settings Shrimpl has now, which include the panel's choices.
        controller.startBuild(packageManager.getPackageInfo(packageName, 0).longVersionCode, WebApp.profile)
        optionsSender = AppOptionsSender(applicationContext)
        val host = OptionsHost()
        appOptions = AppOptions(this, prefs, host)
        backups = AppBackups(this, prefs, host)
        // T6.19, T6.21: what App options changed in this build holds until Shrimpl's answer replaces it.
        WebApp.takeLiveSettings(LiveSettings.of(prefs.liveChoices.applyTo(WebApp.profile)))
        controller.pauseOnPowerSave(WebApp.profile.pauseOnPowerSave)
        controller.runWithScreenOff(WebApp.profile.sessionConfig().runWithScreenOff)
        AdBlocker.start(this)
        watchServiceWorkers()
        pageDownloads = PageDownloadBridge(this, controller, ::inSight, ::tell)
        shareBridge = ShareBridge(this, controller)
        fileAccess = FileAccessBridge(this, controller)

        isLargeOrPc = packageManager.hasSystemFeature(PackageManager.FEATURE_PC) ||
            resources.configuration.smallestScreenWidthDp >= 600
        val resolution = controller.resolveUa(
            WebApp.profile.userAgentMode,
            isLargeOrPc,
            prefs.userChoice,
            prefs.learnedDesktop,
            WebApp.profile.userAgentOverride,
        )
        resolvedMode = resolution.mode

        webView = DesktopWebView(DarkTheme.siteContext(this))
        root = FrameLayout(this)
        pullLayout = PullToRefreshLayout(this).apply {
            addView(webView, ViewGroup.LayoutParams(MATCH_PARENT, MATCH_PARENT))
            // T5.12: read at each touch, so a live setting or the panel's switch applies to the next pull.
            canPull = {
                WebApp.profile.pullToRefreshOn(hasFinePointer(this@MainActivity)) && fullscreenView == null &&
                    !(::elementHider.isInitialized && elementHider.isShowing)
            }
            setOnRefreshListener { reload() }
        }
        root.addView(pullLayout, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        loadingBar = LoadingBar(this)
        root.addView(loadingBar.view)
        setContentView(root)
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
            WebApp.profile.appId,
            "UA mode=${resolvedMode.name} reason=${resolution.reason.label} metadata=$uaMetadataState",
        )

        workspaceMonitor = WorkspaceMonitor(this, controller, ::onWakeEvent)
        workspaceMonitor.register()
        publishOptionsShortcut()

        // T6.8: the start URL loads only when no history was restored.
        val restored = savedInstanceState?.getBundle(STATE_WEBVIEW)?.let { webView.restoreState(it) }
        if (restored == null) webView.loadUrl(WebApp.profile.startUrl)
        handleOptionsIntent(intent)
        if (savedInstanceState == null && WebApp.profile.allowNotifications) requestNotificationPermissionIfNeeded()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleOptionsIntent(intent)
    }

    override fun onStart() {
        super.onStart()
        // T8.4: only what onStop paused.
        // Invariant: lifecycle methods never call pauseTimers() or resumeTimers(); they are process-wide (T8.4).
        if (pausedWhileHidden && webViewAlive) webView.onResume()
        pausedWhileHidden = false
        // T8.5: Android lets the app start its foreground service only while a window shows.
        if (WebApp.profile.stayConnected) ConnectionService.hold(this, taskId)
        // T8.4: Android may have frozen the app while it was hidden, and a site that thinks it never left
        // would wait for its next heartbeat to find its connection gone.
        if (hiddenSinceStop && webViewAlive && controller.isAwake) webView.evaluateJavascript(WAKE_SCRIPT, null)
        hiddenSinceStop = false
        untold?.let(::show)
        untold = null
        // T6.24: the user may be back from allowing it in Android's settings.
        loadFromLocalNetwork()
        optionsSender.fetch(prefs, ::applyAnswer)
        waitingSent = prefs.waiting
        optionsSender.findShrimpl { installed ->
            if (installed == shrimplInstalled) return@findShrimpl
            shrimplInstalled = installed
            optionsPanel?.refresh()
        }
    }

    override fun onStop() {
        super.onStop()
        flushCookies()
        hiddenSinceStop = true
        if (!WebApp.profile.stayConnected && webViewAlive) {
            webView.onPause()
            pausedWhileHidden = true
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        if (webViewAlive) {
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
    }

    /**
     * Gives the activity the light or dark theme the device has now (T3.1). Android doesn't for one that stays through
     * the change, and rebasing the theme isn't enough: the wallpaper's colors were applied to it as their light or dark
     * version (docs/BUILD_NOTES.md, "The activity's theme after a theme change").
     */
    private fun renewTheme() {
        theme.applyStyle(R.style.Theme_Wrapper, true)
        DynamicColors.applyToActivityIfAvailable(this)
    }

    /** Every WebView is removed from its parent and destroyed (T6.9); pending page requests are turned down. */
    override fun onDestroy() {
        AdBlocker.forget(hidingListener)
        contextPopup?.dismiss()
        workspaceMonitor.unregister()
        popups.toList().forEach { it.destroy() }
        questionDialog?.dismiss()
        // The panel's dismiss listener runs after this, once the sender has stopped, so its changes go now.
        sendOptionChanges()
        optionsPanel?.dismiss()
        optionsSender.shutdown() // a change already sent still reaches Shrimpl
        pendingPermissionRequest?.deny()
        pendingPermissionRequest = null
        fileChooserCallback?.onReceiveValue(null)
        fileChooserCallback = null
        pendingChooser = null
        if (::fileAccess.isInitialized) fileAccess.release()
        if (::darkTheme.isInitialized) darkTheme.release()
        // T8.5: a window recreated for a configuration change keeps its task, and the service with it.
        if (!isChangingConfigurations) ConnectionService.release(this, taskId)
        destroyMainWebView()
        super.onDestroy()
    }

    private fun destroyMainWebView() {
        if (!webViewAlive) return
        webViewAlive = false
        pageDownloads.pageGone(webView)
        pullLayout.removeView(webView)
        webView.destroy()
    }

    // ----- Window, insets and theme (docs/TEMPLATE_SPEC.md T3) -----

    /**
     * The window and caption bar color: the custom color, else the system surface color for the
     * current light or dark theme (also for Dynamic, whose page colors only reach the system bars).
     */
    private fun currentHeaderColor(): Int = when {
        WebApp.profile.headerMode == HeaderMode.CUSTOM -> WebApp.profile.headerColor.toColorInt()
        nightMode == Configuration.UI_MODE_NIGHT_YES -> getColor(android.R.color.system_surface_container_dark)
        else -> getColor(android.R.color.system_surface_container_light)
    }

    private fun isDark(color: Int) = HexColor.isDark(color and 0xFFFFFF)

    private fun barStyle(color: Int) = if (isDark(color)) SystemBarStyle.dark(TRANSPARENT) else SystemBarStyle.light(TRANSPARENT, TRANSPARENT)

    /** The page's edge colors arrived or changed; with a Dynamic header and no caption bar, the bars fade to them. */
    private fun onPageColors(top: Int, bottom: Int) {
        if (pageColors == top to bottom) return
        pageColors = top to bottom
        tintLoadingBar()
        if (WebApp.profile.headerMode == HeaderMode.DYNAMIC && !hasCaptionBar) fadeBarsTo(top, bottom)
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
        val under = pageColors?.first ?: if (WebApp.profile.darkMode.isOn()) PAGE_DARK else PAGE_LIGHT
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
        val page = pageColors?.takeIf { WebApp.profile.headerMode == HeaderMode.DYNAMIC && !hasCaptionBar }
        val top = page?.first ?: color
        val bottom = page?.second ?: color

        enableEdgeToEdge(statusBarStyle = barStyle(top), navigationBarStyle = barStyle(bottom))

        barsBackground.top = top
        barsBackground.bottom = bottom
        barsBackground.invalidateSelf()
        webView.setBackgroundColor(color)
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

        // R7.2: the task's label is the profile's name.
        setTaskDescription(
            ActivityManager.TaskDescription.Builder()
                .setLabel(WebApp.profile.name)
                .setPrimaryColor(color)
                .setBackgroundColor(color)
                .build(),
        )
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
        if (WebApp.profile.allowNotifications) NotificationBridge(this, controller).install(webView)
        pageDownloads.install(webView)
        shareBridge.install(webView)
        fileAccess.install(webView)
        // Also without a Dynamic header, which is a live setting: its colors are then known as it is chosen (T3.3).
        PageColors(controller, ::onPageColors).install(webView)
        AdBlocker.observe(hidingListener)
        installHiding()
        PressMenuBridge(controller, ::onPagePress).install(webView)
        PageScrollBridge(controller, pullLayout).install(webView)
        elementHider = ElementHider(this, webView, root, controller, ::onElementHidden) { tell(AppMessage(getString(R.string.hide_nothing), MessageTone.INFO)) }
        elementHider.installRules(WebApp.profile.hiddenElements)
        darkTheme = DarkTheme(this, controller)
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
        val on = FilterList.anyForSettings(WebApp.profile.adBlocking, WebApp.profile.hideAppBanners)
        val script = AdBlocker.hidingScript?.takeIf { on } ?: return
        // Invariant: one nested isFeatureSupported check per androidx.webkit call (T1.3).
        if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
            hidingScript = WebViewCompat.addDocumentStartJavaScript(webView, script, WebApp.profile.allowedOriginRules)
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
            WebApp.profile.userAgentOverride,
        )

        if (mode == UaMode.DESKTOP && WebApp.profile.userAgentOverride.isEmpty()) {
            if (WebViewFeature.isFeatureSupported(WebViewFeature.USER_AGENT_METADATA)) {
                val current = WebSettingsCompat.getUserAgentMetadata(settings)
                if (webView !in uaMetadataChanged) originalUaMetadata = originalUaMetadata ?: current
                val desktop = UserAgentMetadata.Builder(current)
                    .setPlatform("Linux")
                    .setPlatformVersion("")
                    .setMobile(false)
                    .setModel("")
                    .build()
                WebSettingsCompat.setUserAgentMetadata(settings, desktop)
                uaMetadataChanged += webView
                uaMetadataState = "applied"
            } else {
                if (!uaMetadataUnsupportedLogged) {
                    uaMetadataUnsupportedLogged = true
                    Log.w(WebApp.profile.appId, "WebView lacks USER_AGENT_METADATA; desktop UA metadata not applied")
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
        CookieManager.getInstance().apply {
            setAcceptCookie(true)
            setAcceptThirdPartyCookies(view, true)
        }
    }

    // ----- Navigation routing (T6.6, T6.10) -----

    /** Returns true when the main-frame navigation is handled here instead of loading in place (T6.6, T6.10). */
    private fun routeMainFrame(url: String): Boolean {
        if (applyStoreRedirectFallback(url)) return true
        return when (controller.classify(url)) {
            UrlClass.INTERNAL, UrlClass.OAUTH, UrlClass.PASSTHROUGH -> false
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

    private fun applyStoreRedirectFallback(url: String): Boolean {
        if (!WebApp.profile.uaStoreRedirectFallback || !WebApp.profile.uaFeaturesActive) return false
        if (resolvedMode != UaMode.MOBILE || prefs.userChoice != null || prefs.learnedDesktop) return false
        val windowOpen = storeWindowOpenedAt != 0L &&
            SystemClock.elapsedRealtime() - storeWindowOpenedAt <= STORE_REDIRECT_WINDOW_MS
        if (!windowOpen || !controller.isStoreRedirect(url)) return false
        prefs.learnedDesktop = true
        resolvedMode = UaMode.DESKTOP
        applyWebSettings(webView, UaMode.DESKTOP)
        webView.loadUrl(WebApp.profile.startUrl)
        Log.i(WebApp.profile.appId, "Store redirect on a mobile UA; switched to desktop UA")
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
            fail(R.string.link_no_app)
        } catch (_: ActivityNotFoundException) {
            val fallback = intent.getStringExtra(EXTRA_BROWSER_FALLBACK_URL)
            if (fallback != null && isHttpUrl(fallback)) {
                when (controller.classify(fallback)) {
                    UrlClass.INTERNAL, UrlClass.OAUTH -> webView.loadUrl(fallback)
                    else -> openExternal(fallback)
                }
            } else {
                fail(R.string.link_no_app)
            }
        }
    }

    /** Starts [intent], which a page's link built; no app, or one this app may not start, is a message. */
    private fun startSafely(intent: Intent) {
        try {
            startActivity(intent)
        } catch (_: ActivityNotFoundException) {
            fail(R.string.link_no_app)
        } catch (_: SecurityException) {
            fail(R.string.link_no_app)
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
         * ([WebApp.profile], [pageHost], [opening], AdBlocker's filter) and [DesktopSessionController.classify].
         */
        override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
            if (request.isForMainFrame) opening = request.url.withoutFragment()
            return AdBlocker.intercept(request, controller, pageHost)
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
        }

        override fun onPageCommitVisible(view: WebView, url: String?) {
            // T5.12: the reloaded page shows; the loading bar carries on with the rest.
            pullLayout.isRefreshing = false
        }

        override fun onPageFinished(view: WebView, url: String?) {
            loadingBar.finished()
            pullLayout.isRefreshing = false
            offerOptionsHint()
        }

        /** The site is on the local network, which Android 17 keeps from an app without its permission (T6.24). */
        override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
            if (request.isForMainFrame && LOCAL_NETWORK_ERROR in error.description) askForLocalNetwork(request.url)
        }

        /** The page the window is opening may ask about its certificate (T6.25); what a page loads may not. */
        override fun onReceivedSslError(view: WebView, handler: SslErrorHandler, error: SslError) =
            answerCertificate(handler, error, isPage = error.url.toUri().withoutFragment() == opening)

        /** Removes and destroys the crashed WebView and recreates the activity (T6.7). */
        override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
            Log.w(WebApp.profile.appId, "Renderer gone (crashed=${detail.didCrash()}); recreating")
            destroyMainWebView()
            recreate()
            return true
        }
    }

    // ----- Popups (T6.6) -----

    private inner class Popup(private val isDialog: Boolean) {
        val view = WebView(this@MainActivity)
        private var dialog: Dialog? = null
        private var decided = false
        private var destroyed = false

        /** Returns true when the navigation must not load in the popup. */
        fun onNavigation(url: String): Boolean {
            if (destroyed) return true
            if (decided) return routePopupNavigation(url)
            if (url == "about:blank") return false
            if (AdBlocker.blocksPopup(url, controller, pageHost)) {
                // T6.20: an ad popup never shows, nor reaches the browser as an external page would.
                decided = true
                destroyLater()
                return true
            }
            decided = true
            val urlClass = controller.classify(url)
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
            UrlClass.INTERNAL, UrlClass.OAUTH, UrlClass.PASSTHROUGH -> false
            UrlClass.EXTERNAL -> {
                // T6.20: a popup that turns into an ad later (a redirect, a popunder) closes then.
                if (AdBlocker.blocksPopup(url, controller, pageHost)) dismiss() else openExternal(url)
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
            dialog = Dialog(this@MainActivity).apply {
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
            AdBlocker.intercept(request, controller, pageHost)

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
                    PermissionRequest.RESOURCE_AUDIO_CAPTURE -> WebApp.profile.allowMicrophone
                    PermissionRequest.RESOURCE_VIDEO_CAPTURE -> WebApp.profile.allowCamera
                    PermissionRequest.RESOURCE_PROTECTED_MEDIA_ID -> WebApp.profile.allowProtectedMedia
                    else -> false
                }
            }
            if (allowed.isEmpty()) {
                request.deny()
                return
            }
            val needed = allowed.mapNotNull(::runtimePermissionFor).distinct()
            prefs.clearAsked(needed.filter(::isGranted))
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
            if (!WebApp.profile.allowLocation || controller.classify(origin) != UrlClass.INTERNAL) {
                callback.invoke(origin, false, false)
                return
            }
            prefs.clearAsked(LOCATION_PERMISSIONS.filter(::isGranted))
            if (hasLocationPermission()) {
                callback.invoke(origin, true, false)
                return
            }
            pendingGeolocation?.let { (previous, previousCallback) -> previousCallback.invoke(previous, false, false) }
            pendingGeolocation = origin to callback
            requestForPage(origin.toUri().host ?: origin, LOCATION_PERMISSIONS, locationPermissionLauncher::launch) {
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

    private fun isGranted(permission: String): Boolean =
        ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED

    private fun grantPermittedResources(request: PermissionRequest, resources: List<String>) {
        val granted = resources.filter { resource -> runtimePermissionFor(resource)?.let(::isGranted) ?: true }
        if (granted.isEmpty()) request.deny() else request.grant(granted.toTypedArray())
    }

    /** Answers the waiting media request with the resources Android now allows. */
    private fun finishMediaRequest() {
        val request = pendingPermissionRequest ?: return
        pendingPermissionRequest = null
        prefs.clearAsked(pendingPermissionResources.mapNotNull(::runtimePermissionFor).filter(::isGranted))
        grantPermittedResources(request, pendingPermissionResources)
        // T8.5: a call just allowed keeps the microphone or camera when hidden; Android adds the type
        // only while the window shows.
        if (WebApp.profile.stayConnected) ConnectionService.hold(this, taskId)
    }

    /** Answers the waiting location request: precise or approximate, whichever the user allowed. */
    private fun finishGeolocation() {
        val (origin, callback) = pendingGeolocation ?: return
        pendingGeolocation = null
        prefs.clearAsked(LOCATION_PERMISSIONS.filter(::isGranted))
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
        prefs.clearAsked(listOf(Manifest.permission.ACCESS_LOCAL_NETWORK))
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
            if (isPage) tellUnopened(error.url, getString(R.string.certificate_invalid), MessageTone.ERROR)
            return
        }
        val decline = {
            certificateQuestion = null
            handler.cancel()
            tellUnopened(error.url, getString(R.string.certificate_declined, host), MessageTone.INFO)
        }
        val explanation = if (answer == CertificateAnswer.ASK_AGAIN) {
            listOf(getString(R.string.certificate_explain_changed), getString(R.string.certificate_trust))
        } else {
            listOf(getString(R.string.certificate_explain), getString(R.string.certificate_remembered))
        }
        dropCertificateQuestion()
        val dialog = askOverPage(R.drawable.ic_certificate, getString(R.string.certificate_title, host), explanation, R.string.action_cancel, decline) {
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
        val message = AppMessage(text, tone, R.string.action_try_again) { if (webViewAlive) webView.loadUrl(url) }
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
     * down); once Android no longer asks, a message says the permission is off, with Settings.
     * [finish] answers this request only, so a dialog replaced by another request's turns its own down.
     */
    private fun requestForPage(host: String, missing: List<String>, launch: (Array<String>) -> Unit, finish: () -> Unit) {
        val plan = PermissionPlan.of(missing, prefs::wasAsked, ::shouldShowRequestPermissionRationale)
        if (plan.blocked.isNotEmpty()) showPermissionOff(plan.blocked)
        if (plan.ask.isEmpty()) {
            finish()
            return
        }
        val ask = {
            prefs.markAsked(plan.ask)
            launch(plan.ask.toTypedArray())
        }
        if (!plan.explainFirst) {
            ask()
            return
        }
        val labels = PermissionLabels.of(plan.ask)
        permissionQuestion = askOverPage(labels.icon, getString(labels.title), listOf(getString(labels.explanation, host, WebApp.profile.name)), R.string.action_not_now, finish, ask)
    }

    /**
     * Asks [title] over the page, with [explanation] under it in paragraphs. Continue runs [onContinue]; the button
     * [no], Back, selecting outside and another question taking this one's place run [onNo].
     */
    private fun askOverPage(@DrawableRes icon: Int, title: String, explanation: List<String>, @StringRes no: Int, onNo: () -> Unit, onContinue: () -> Unit): AlertDialog {
        val paragraphs = explanation.map {
            OptionRows.text(this, it, com.google.android.material.R.attr.textAppearanceBodyMedium, secondary = true)
        }
        questionDialog?.cancel()
        val dialog = MaterialAlertDialogBuilder(this)
            .setIcon(icon)
            .setTitle(title)
            .setView(OptionDialogs.body(this, paragraphs))
            .setNegativeButton(no) { _, _ -> onNo() }
            .setPositiveButton(R.string.action_continue) { _, _ -> onContinue() }
            .setOnCancelListener { onNo() }
            .setOnDismissListener { gone -> if (questionDialog === gone) questionDialog = null }
            .show()
        // A site's name is part of what is asked, so all of it shows; Material cuts a title off after a line or two.
        dialog.findViewById<TextView>(androidx.appcompat.R.id.alertTitle)?.showAll()
        questionDialog = dialog
        return dialog
    }

    private fun TextView.showAll() {
        isSingleLine = false
        maxLines = Int.MAX_VALUE
        ellipsize = null
    }

    /** Says [permissions] are off for this app, once per window each, with a way to its Settings page. */
    private fun showPermissionOff(permissions: List<String>) {
        if (!offShown.addAll(permissions)) return
        tell(AppMessage(getString(PermissionLabels.of(permissions).off), MessageTone.INFO, R.string.action_settings) {
            startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)))
        })
    }

    /** The words and icon for a set of permissions: camera, microphone, both, location, or the local network. */
    private enum class PermissionLabels(val title: Int, val off: Int, val icon: Int, val explanation: Int = R.string.permission_explain_one) {
        CAMERA(R.string.permission_title_camera, R.string.permission_off_camera, R.drawable.ic_permission_camera),
        MICROPHONE(R.string.permission_title_microphone, R.string.permission_off_microphone, R.drawable.ic_permission_microphone),
        CAMERA_MICROPHONE(
            R.string.permission_title_camera_microphone,
            R.string.permission_off_camera_microphone,
            R.drawable.ic_permission_camera,
            R.string.permission_explain_many,
        ),
        LOCATION(R.string.permission_title_location, R.string.permission_off_location, R.drawable.ic_permission_location),
        LOCAL_NETWORK(
            R.string.permission_title_local_network,
            R.string.permission_off_local_network,
            R.drawable.ic_permission_local_network,
            R.string.permission_explain_local_network,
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
            fail(R.string.link_no_app)
        }
    }

    /**
     * An app that declares the camera permission must hold it to start the camera app; one without it
     * (the web app doesn't use the camera, R7.3) can start it freely, as the camera app takes the photo.
     */
    private fun cameraNeedsPermission(): Boolean {
        val declared = packageManager.getPackageInfo(packageName, PackageManager.PackageInfoFlags.of(PackageManager.GET_PERMISSIONS.toLong()))
            .requestedPermissions.orEmpty()
        return Manifest.permission.CAMERA in declared && !isGranted(Manifest.permission.CAMERA)
    }

    /**
     * Camera intents that write a full-size photo or video to this app's cache, shared through its
     * FileProvider; files a day old are cleared first, since pages read theirs soon after picking.
     */
    private fun cameraIntents(choice: CaptureChoice): List<Intent> {
        val dir = File(cacheDir, CAMERA_DIR).apply { mkdirs() }
        val stale = System.currentTimeMillis() - CAMERA_FILE_LIFETIME_MS
        dir.listFiles()?.forEach { if (it.lastModified() < stale) it.delete() }
        val stamp = System.currentTimeMillis()
        val kinds = listOfNotNull(
            if (choice.photo) Triple(MediaStore.ACTION_IMAGE_CAPTURE, "photo-$stamp.jpg", "image/jpeg") else null,
            if (choice.video) Triple(MediaStore.ACTION_VIDEO_CAPTURE, "video-$stamp.mp4", "video/mp4") else null,
        )
        cameraFiles = kinds.map { (_, name, _) ->
            val file = File(dir, name)
            file to FileProvider.getUriForFile(this, "$packageName$FILE_PROVIDER_SUFFIX", file)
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

    /** Asks for POST_NOTIFICATIONS on a fresh launch when it isn't granted (T7.5). */
    private fun requestNotificationPermissionIfNeeded() {
        if (!isGranted(Manifest.permission.POST_NOTIFICATIONS)) {
            askingForNotifications = true
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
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
            pageDownloads.save(view, url) { sent -> if (!sent) fail(R.string.download_unsupported) }
            return
        }
        if (!isHttpUrl(url)) {
            fail(R.string.download_unsupported)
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
                CookieManager.getInstance().getCookie(url)?.let { addRequestHeader("Cookie", it) }
                addRequestHeader("User-Agent", userAgent)
                if (!mimeType.isNullOrBlank()) setMimeType(mimeType)
                setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, fileName)
                setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
            }
            getSystemService(DownloadManager::class.java).enqueue(request)
            // The system's own notification says it too.
            if (inSight()) tell(AppMessage(getString(R.string.download_started, fileName), MessageTone.INFO))
        } catch (_: RuntimeException) {
            tell(AppMessage(getString(R.string.download_failed, fileName), MessageTone.ERROR))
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
        val actions = controller.contextMenuActions(hit)
        val fromKey = menuFromKey
        if (actions.isEmpty()) {
            awaitPressMenu(x, y, fromKey)
            return false
        }
        val extra = result.extra
        showMenu(x, y, actions) { action -> performMenuAction(action, hit, extra, x, y, fromKey) }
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

    /** Shows the menu with Hide element and App options (T5.5), unless a menu is open already. */
    private fun showPlainMenu(x: Float, y: Float, fromKey: Boolean) {
        if (!webViewAlive || webView.textMenuOpen || contextPopup?.isShowing == true || isFinishing) return
        showMenu(x, y, controller.plainMenuActions()) { action -> performMenuAction(action, HitType.OTHER, null, x, y, fromKey) }
    }

    /** The menu of [actions] at [x], [y] (T5.5). */
    private fun showMenu(x: Float, y: Float, actions: List<MenuAction>, perform: (MenuAction) -> Unit) {
        // Two items need no divider between them.
        val divided = actions != controller.plainMenuActions()
        val items = actions.map { action ->
            val (icon, label) = when (action) {
                MenuAction.APP_OPTIONS -> R.drawable.ic_menu_app_options to R.string.app_options
                MenuAction.COPY_LINK -> R.drawable.ic_menu_copy_link to R.string.menu_copy_link
                MenuAction.OPEN_LINK -> R.drawable.ic_menu_open_link to R.string.menu_open_link
                MenuAction.SAVE_IMAGE -> R.drawable.ic_menu_save_image to R.string.menu_save_image
                MenuAction.HIDE_ELEMENT -> R.drawable.ic_menu_hide_element to R.string.menu_hide_element
            }
            ContextMenuPopup.Item(icon, getString(label), dividerAbove = divided && action == MenuAction.APP_OPTIONS) { perform(action) }
        }
        contextPopup?.dismiss()
        contextPopup = ContextMenuPopup.show(webView, x, y, items)
    }

    /** [x], [y] is where the menu opened, for Hide element (T5.10); [fromKey] when the menu key opened it. */
    private fun performMenuAction(action: MenuAction, hit: HitType, extra: String?, x: Float, y: Float, fromKey: Boolean) {
        when (action) {
            MenuAction.COPY_LINK -> withLinkUrl(hit, extra) { url ->
                val clipboard = getSystemService(ClipboardManager::class.java)
                clipboard.setPrimaryClip(ClipData.newPlainText(getString(R.string.menu_copy_link), url))
            }
            MenuAction.OPEN_LINK -> withLinkUrl(hit, extra, ::openExternal)
            MenuAction.SAVE_IMAGE ->
                if (extra != null) download(webView, extra, null, null) else fail(R.string.download_unsupported)
            MenuAction.APP_OPTIONS -> showAppOptions()
            MenuAction.HIDE_ELEMENT -> {
                optionsHintSeen()
                elementHider.start(x, y, fromKey)
            }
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
            KeyAction.NEW_WINDOW -> startActivity(
                Intent(this, MainActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_MULTIPLE_TASK),
            )
            KeyAction.PRINT -> printPage()
            KeyAction.APP_OPTIONS -> showAppOptions()
            KeyAction.NONE -> Unit
        }
    }

    /** Ctrl+P: the system print dialog for the page, which can also save it as a PDF (T6.14; desktop Printing_Support). */
    private fun printPage() {
        val name = webView.title?.takeIf(String::isNotBlank) ?: WebApp.profile.name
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
        val appShortcuts = WebApp.profile.appShortcuts.map {
            KeyboardShortcutInfo(it.label, KeyEvent.keyCodeFromString(it.keyName), metaStateOf(it.modifiers))
        }
        data += KeyboardShortcutGroup(WebApp.profile.name, appShortcuts)
        data += KeyboardShortcutGroup(
            getString(R.string.shortcut_group_window),
            listOf(
                KeyboardShortcutInfo(getString(R.string.shortcut_reload), KeyEvent.KEYCODE_R, KeyEvent.META_CTRL_ON),
                KeyboardShortcutInfo(getString(R.string.shortcut_stop_loading), KeyEvent.KEYCODE_ESCAPE, 0),
                KeyboardShortcutInfo(getString(R.string.shortcut_zoom_in), KeyEvent.KEYCODE_EQUALS, KeyEvent.META_CTRL_ON),
                KeyboardShortcutInfo(getString(R.string.shortcut_zoom_out), KeyEvent.KEYCODE_MINUS, KeyEvent.META_CTRL_ON),
                KeyboardShortcutInfo(getString(R.string.shortcut_zoom_reset), KeyEvent.KEYCODE_0, KeyEvent.META_CTRL_ON),
                KeyboardShortcutInfo(getString(R.string.shortcut_print), KeyEvent.KEYCODE_P, KeyEvent.META_CTRL_ON),
                KeyboardShortcutInfo(getString(R.string.app_options), KeyEvent.KEYCODE_COMMA, KeyEvent.META_CTRL_ON),
                KeyboardShortcutInfo(getString(R.string.context_menu_title), KeyEvent.KEYCODE_F10, KeyEvent.META_SHIFT_ON),
            ) + newWindowShortcutInfo(),
        )
    }

    private fun newWindowShortcutInfo(): List<KeyboardShortcutInfo> {
        val shortcut = WebApp.profile.newWindowShortcutSpec ?: return emptyList()
        if (!WebApp.profile.enableMultiWindow) return emptyList()
        return listOf(
            KeyboardShortcutInfo(
                getString(R.string.shortcut_new_window),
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
        get() = WebApp.profile.uaUserToggle && WebApp.profile.uaFeaturesActive

    /** App options (T5.8) while it shows. */
    private var optionsPanel: AppOptionsPanel? = null

    /** The host of the main page, for ad blocking's `$domain=` rules (T6.19); read on WebView's network thread. */
    @Volatile
    private var pageHost: String = WebApp.profile.startUrl.toUri().host.orEmpty()

    /**
     * Puts service workers' requests through the same filter (T6.19); they have no page, so the start
     * address's host stands in for it. Process-wide, set by whichever window starts first.
     */
    private fun watchServiceWorkers() {
        // The start URL is fixed for the build (live settings don't change it), so it is parsed once.
        val startHost = WebApp.profile.startUrl.toUri().host.orEmpty()
        ServiceWorkerController.getInstance().setServiceWorkerClient(object : ServiceWorkerClient() {
            override fun shouldInterceptRequest(request: WebResourceRequest): WebResourceResponse? =
                AdBlocker.intercept(request, controller, startHost)
        })
    }

    /** Whether onStop paused the page (T8.4), so onStart resumes only what it paused. */
    private var pausedWhileHidden = false

    /** The window was hidden since the last onStart, so the page gets the wake events when it shows (T8.4). */
    private var hiddenSinceStop = false
    private lateinit var optionsSender: AppOptionsSender

    /** What App options changed, sent to Shrimpl once it closes (T5.8) or opens a page there. */
    private var unsent = LiveChanges()

    /** What waited for a rebuild (T5.13) when Shrimpl was last told, in [AppOptionsSender.fetch] or with [unsent]. */
    private var waitingSent = RebuildChanges()

    /** Whether the Shrimpl that built this app is installed (T5.13); taken to be until the first answer. */
    private var shrimplInstalled = true

    private lateinit var appOptions: AppOptions

    /** Opens App options (T5.8) with the options this app has, replacing one already open. */
    private fun showAppOptions() {
        optionsPanel?.dismiss()
        optionsHintSeen()
        val panel = AppOptionsPanel(this, appOptions) { closed ->
            if (optionsPanel === closed) optionsPanel = null
            sendOptionChanges()
            fromOptions = closed.stayingMessage?.also(::tell)
        }
        optionsPanel = panel
        panel.show()
        fromOptions?.takeIf(messages::withdraw)?.let(panel::tell)
        fromOptions = null
    }

    /**
     * An error that App options still showed as they closed, which goes on over the page (T3.5). It goes back with
     * them, where what failed can be tried again.
     */
    private var fromOptions: AppMessage? = null

    /** What App options reads from this window and does to it. */
    private inner class OptionsHost : AppOptions.App, AppBackups.App {
        override val options: List<AppOption> get() = controller.appOptions(uaToggleEnabled)
        override val siteLayout: UaMode get() = resolvedMode
        override val zoom: Int get() = controller.zoom
        override val pullsToRefresh: Boolean get() = WebApp.profile.pullToRefreshOn(hasFinePointer(this@MainActivity))
        override val shrimplInstalled: Boolean get() = this@MainActivity.shrimplInstalled

        override fun zoomBy(direction: Int) {
            this@MainActivity.zoom(direction)
        }

        override fun change(changes: LiveChanges) {
            unsent += changes
            changeLiveSettings(changes)
        }

        override val backups: BackupActions get() = this@MainActivity.backups

        override fun pickNewFile(name: String) = pick { saveBackupLauncher.launch(name) }

        // Other apps may have given the file one of the general types.
        override fun pickFile() = pick { openBackupLauncher.launch(arrayOf(SettingsBackup.MIME_TYPE, "text/plain", "application/octet-stream")) }

        private fun pick(launch: () -> Unit) = try {
            launch()
        } catch (e: ActivityNotFoundException) {
            Log.w(WebApp.profile.appId, "This device has no file picker: ${e.message}")
            fail(R.string.backup_no_picker)
        }

        override fun tell(message: AppMessage) {
            if (optionsPanel == null) showAppOptions()
            this@MainActivity.tell(message)
        }

        override fun ask(step: BackupStep) {
            if (optionsPanel == null) showAppOptions()
            optionsPanel?.askBackup(step)
        }

        override fun refresh() {
            optionsPanel?.refresh()
        }

        override fun openShrimpl(method: String, extras: Bundle) {
            // What Shrimpl shows and rebuilds has the live settings as they are here.
            sendOptionChanges()
            optionsSender.screen(method, extras) { screen ->
                if (!isDestroyed && !openScreen(screen)) fail(R.string.rebuild_no_shrimpl_page)
            }
        }

        private fun fail(@StringRes message: Int) = tell(AppMessage(getString(message), MessageTone.ERROR))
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
            Log.w(WebApp.profile.appId, "Shrimpl's page can't open: ${e.message}")
            false
        }
    }

    /**
     * Makes [changes] to the live settings here (T5.8): applied to the page showing, and kept in this build until
     * Shrimpl answers.
     */
    private fun changeLiveSettings(changes: LiveChanges) {
        val before = WebApp.profile
        prefs.liveChoices += changes
        WebApp.takeLiveSettings(LiveSettings.of(changes.applyTo(before)))
        val lists = WebApp.profile.adBlocking != before.adBlocking || WebApp.profile.hideAppBanners != before.hideAppBanners
        if (lists) AdBlocker.start(this)
        applyLiveSettings(before)
        // Requests the page already made stay, as does a banner already showing; reloading shows the
        // page as the new lists load it.
        if (lists) webView.reload()
    }

    // ----- Hidden elements (T5.10, T5.11) -----

    /** Hide element hid [element] (T5.10): it stays hidden, and Undo shows it again. */
    private fun onElementHidden(element: HiddenElement) {
        val before = WebApp.profile.hiddenElements
        val after = HiddenElements.add(before, element)
        if (after == before) return
        changeHiddenElements(after)
        tell(AppMessage(getString(R.string.hide_done), MessageTone.SUCCESS, R.string.action_undo) { changeHiddenElements(before) })
    }

    /**
     * Makes [list] what is hidden (T5.10), and sends it to Shrimpl at once, so the edit page and a rebuild
     * keep it (docs/SHRIMPL_SPEC.md R11.9).
     */
    private fun changeHiddenElements(list: List<HiddenElement>) {
        val changes = LiveChanges(hiddenElements = list)
        changeLiveSettings(changes)
        optionsSender.send(changes, prefs)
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
        optionsHint = AppMessage(getString(R.string.options_hint), MessageTone.INFO, stays = true, onAction = ::optionsHintSeen).also(messages::stand)
        messageLayer.bringToFront()
    }

    /** The hint was dealt with: it goes, and never shows again in this app. */
    private fun optionsHintSeen() {
        if (!prefs.optionsHintSeen) prefs.optionsHintSeen = true
        if (optionsHint != null) messages.stand(null)
    }

    /** Messages over the page (T3.5). */
    private val messages by lazy {
        MessageHost(this, MessageHost.MAX_WIDTH_DP).also { host ->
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

    /** What there was to [tell] while the window was hidden, the last if there was more: one shows at a time (T3.5). */
    private var untold: AppMessage? = null

    /** Shows [message], or keeps it until the window is back if it is hidden: it would go before anyone saw it. */
    internal fun tell(message: AppMessage) {
        if (inSight()) show(message) else untold = message
    }

    /** Takes [message] back wherever it is: over the page, in App options, or waiting for the window to be back. */
    private fun takeBack(message: AppMessage) {
        if (untold === message) untold = null
        messages.withdraw(message)
        optionsPanel?.withdraw(message)
    }

    /** Shows [message] in App options while that is open, else over the bottom of the page, in front of what else is there. */
    private fun show(message: AppMessage) {
        optionsPanel?.let { return it.tell(message) }
        messages.show(message)
        messageLayer.bringToFront()
    }

    /**
     * Sends App options' changes to Shrimpl when it closes in any way (its close button, Back, a tap
     * outside, the activity ending) and before it opens a page there, so the edit page never misses a
     * change that already applies here.
     */
    private fun sendOptionChanges() {
        if (unsent == LiveChanges() && prefs.waiting == waitingSent) return
        optionsSender.send(unsent, prefs)
        unsent = LiveChanges()
        waitingSent = prefs.waiting
    }

    /**
     * Takes the live settings Shrimpl has now (T5.9). They already hold what App options chose
     * (docs/SHRIMPL_SPEC.md R11.9), so its own choices give way to them, except any not sent yet.
     */
    private fun applyAnswer(answer: AppOptionsSender.Answer) {
        if (!webViewAlive) return
        val before = WebApp.profile
        WebApp.takeLiveSettings(LiveSettings.of(unsent.applyTo(answer.settings.applyTo(before))))
        prefs.liveChoices = unsent
        applyLiveSettings(before)
        answer.restored?.takeIf { it.id != prefs.restored }?.let { restored ->
            // T5.14: restored in Shrimpl, for this build; Shrimpl stops sending it once it is told that it was taken.
            prefs.waiting = RebuildChanges.between(WebApp.profile, restored.waiting.applyTo(WebApp.profile))
            prefs.restored = restored.id
            optionsSender.send(LiveChanges(), prefs)
            waitingSent = prefs.waiting
        }
        AdBlocker.update(this, answer.authority, answer.listVersions)
        optionsPanel?.refresh()
    }

    /**
     * Applies to the page showing the live settings that changed since [before], but not the block lists, which the
     * caller loads.
     */
    private fun applyLiveSettings(before: Profile) {
        val now = WebApp.profile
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
        webView.loadUrl(WebApp.profile.startUrl)
    }

    /** The launcher shortcut that opens App options (T5.8), in the app icon's menu. */
    private fun publishOptionsShortcut() {
        val shortcut = ShortcutInfoCompat.Builder(this, SHORTCUT_APP_OPTIONS)
            .setShortLabel(getString(R.string.app_options))
            .setLongLabel(getString(R.string.app_options))
            .setIcon(IconCompat.createWithResource(this, R.mipmap.ic_launcher))
            .setIntent(
                Intent(this, MainActivity::class.java)
                    .setAction(Intent.ACTION_VIEW)
                    .putExtra(EXTRA_APP_OPTIONS, prefs.shortcutToken),
            )
            .build()
        ShortcutManagerCompat.setDynamicShortcuts(this, listOf(shortcut))
    }

    /**
     * Opens App options when the launcher shortcut started this activity. The activity is exported (it
     * is the launcher's), so only the shortcut's own token counts (android-intent-security skill).
     */
    private fun handleOptionsIntent(intent: Intent?) {
        val token = intent?.getStringExtra(EXTRA_APP_OPTIONS) ?: return
        intent.removeExtra(EXTRA_APP_OPTIONS)
        setIntent(intent)
        if (token != prefs.shortcutToken) return
        ShortcutManagerCompat.reportShortcutUsed(this, SHORTCUT_APP_OPTIONS)
        showAppOptions()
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
                webView.pauseTimers()
            }
            WakeEvent.WAKE -> {
                webView.setWorkspaceAwake(true)
                webView.onResume()
                webView.resumeTimers()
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
        val cookies = CookieManager.getInstance()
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

        /** Where camera photos and videos for file inputs go, in the cache (res/xml/shared_files.xml). */
        const val CAMERA_DIR = "camera"
        const val CAMERA_FILE_LIFETIME_MS = 24 * 60 * 60 * 1000L

        /**
         * The FileProvider's authority after the package name. Invariant: it matches the manifest's
         * `applicationId` + ".files", which Shrimpl's patcher renames with the package (R8.2).
         */
        const val FILE_PROVIDER_SUFFIX = ".files"
        const val MATCH_PARENT = ViewGroup.LayoutParams.MATCH_PARENT
        const val TRANSPARENT = android.graphics.Color.TRANSPARENT
        const val BAR_FADE_MS = 250L
        /** The page color the loading bar (T6.23) assumes before the page's own is known. */
        const val PAGE_LIGHT = 0xFFFFFF
        const val PAGE_DARK = 0x121212
        const val STATE_WEBVIEW = "webview_state"
        const val SHORTCUT_APP_OPTIONS = "app_options"
        const val EXTRA_APP_OPTIONS = "app_options"
        const val EXTRA_BROWSER_FALLBACK_URL = "browser_fallback_url"
        val LOCATION_PERMISSIONS = listOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
        const val URI_GRANT_FLAGS = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION or
            Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION or Intent.FLAG_GRANT_PREFIX_URI_PERMISSION

        /** One background thread for cookie writes, shared by every window. */
        val cookieWriter: ExecutorService = Executors.newSingleThreadExecutor()
        const val STORE_REDIRECT_WINDOW_MS = 10_000L
        const val POPUP_FRACTION = 0.9f

        /** How long another menu has to open before the app shows its own (T5.5); longer than the page takes to answer. */
        const val PRESS_MENU_WAIT_MS = 600L

        const val WAKE_SCRIPT =
            "window.dispatchEvent(new Event('online'));window.dispatchEvent(new Event('focus'));"
    }
}
