package com.valghora.shrimpl.ui.icons

import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.drawable.Drawable
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.IntentCompat
import androidx.core.graphics.drawable.toBitmap
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewmodel.compose.viewModel
import com.valghora.shrimpl.R
import com.valghora.shrimpl.core.icons.IconException
import com.valghora.shrimpl.icons.IconImages
import com.valghora.shrimpl.ui.common.AppMessage
import com.valghora.shrimpl.ui.common.BUTTON_MARGIN
import com.valghora.shrimpl.ui.common.ButtonRow
import com.valghora.shrimpl.ui.common.CenteredPopup
import com.valghora.shrimpl.ui.common.FadingColumn
import com.valghora.shrimpl.ui.common.FullSheet
import com.valghora.shrimpl.ui.common.LocalPageMessages
import com.valghora.shrimpl.ui.common.MessageState
import com.valghora.shrimpl.ui.common.NOTICE_MARGIN
import com.valghora.shrimpl.ui.common.PageFocus
import com.valghora.shrimpl.ui.common.SMALL_POPUP_WIDTH
import com.valghora.shrimpl.ui.common.StayingMessage
import com.valghora.shrimpl.ui.common.Tone
import com.valghora.shrimpl.ui.common.asHeading
import com.valghora.shrimpl.ui.common.launch
import com.valghora.shrimpl.ui.common.rememberPageMessages
import com.valghora.shrimpl.ui.common.rememberFullSheetState
import com.valghora.shrimpl.ui.common.sheetColor
import com.valghora.shrimpl.ui.common.showsPopups
import com.valghora.shrimpl.ui.theme.AppShapes
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** An installed icon pack that can hand back one icon on request. */
private data class IconPackApp(val packageName: String, val label: String, val icon: Drawable)

/** What the picker says went wrong, kept while the window is recreated. */
internal class CustomIconMessages : ViewModel() {
    val state = MessageState()
}

/**
 * Where a custom icon can come from (docs/SHRIMPL_SPEC.md R10.1): Photos and Files for a standalone
 * image, and every installed icon pack that answers the launchers' "pick icon" request, which opens
 * the pack's own picker. A bottom sheet, or a popup with Cancel where the window shows two panes (R1.1).
 * [onPicked] gets the image bytes, whether the image fills the icon shape, and where it came from. A source that
 * fails says so under the title of the sheet or popup itself (R1.7), which would cover the page's messages.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun CustomIconSheet(onPicked: (bytes: ByteArray, maskable: Boolean, origin: String) -> Unit, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val messages = viewModel { CustomIconMessages() }.state
    val focus = remember { PageFocus() }
    val gone = {
        messages.clearError()
        onDismiss()
    }
    val scope = rememberCoroutineScope()
    val sheetState = rememberFullSheetState()
    val popup = showsPopups()
    // Slides the sheet away before it leaves the composition; a popup just closes.
    fun close() {
        if (popup) gone() else scope.launch { sheetState.hide() }.invokeOnCompletion { gone() }
    }
    val packs by produceState(emptyList<IconPackApp>()) { value = withContext(Dispatchers.IO) { iconPacks(context) } }

    fun fail(text: Int) = messages.show(AppMessage(Tone.ERROR) { it.getString(text) })

    // Photos and files fill the icon shape; they are cropped to a centered square first.
    fun useImage(uri: Uri?, origin: String) {
        if (uri == null) return
        scope.launch {
            val png = withContext(Dispatchers.IO) { readSquare(context, uri) }
            if (png == null) {
                fail(R.string.icon_unreadable)
            } else {
                onPicked(png, true, origin)
                close()
            }
        }
    }
    val photoOrigin = stringResource(R.string.icon_source_photos)
    val fileOrigin = stringResource(R.string.icon_source_files)
    val photos = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { useImage(it, photoOrigin) }
    val files = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { useImage(it, fileOrigin) }
    // The package of the pack whose picker is open; saved, since the activity may be recreated while it is.
    var pendingPack by rememberSaveable { mutableStateOf<String?>(null) }
    val pack = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val packPackage = pendingPack ?: return@rememberLauncherForActivityResult
        pendingPack = null
        val from = packs.firstOrNull { it.packageName == packPackage }?.label ?: packPackage
        val data = result.data ?: return@rememberLauncherForActivityResult
        scope.launch {
            // Icon packs keep their own shape, so they are not treated as filling it.
            val png = withContext(Dispatchers.IO) { packIcon(context, data, packPackage) }
            if (png == null) {
                fail(R.string.icon_unreadable)
            } else {
                onPicked(png, false, from)
                close()
            }
        }
    }

    val sources: @Composable (Modifier) -> Unit = { modifier ->
        FlowRow(
            modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Source(photoOrigin, onClick = {
                messages.clearError()
                photos.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly), onNoApp = { fail(R.string.no_file_picker) })
            }) {
                Icon(painterResource(R.drawable.ic_source_photos), contentDescription = null, tint = MaterialTheme.colorScheme.onPrimaryContainer)
            }
            Source(fileOrigin, onClick = {
                messages.clearError()
                files.launch(arrayOf("image/*"), onNoApp = { fail(R.string.no_file_picker) })
            }) {
                Icon(painterResource(R.drawable.ic_source_files), contentDescription = null, tint = MaterialTheme.colorScheme.onPrimaryContainer)
            }
            packs.forEach { app ->
                Source(app.label, onClick = {
                    messages.clearError()
                    pendingPack = app.packageName
                    pack.launch(Intent(ACTION_PICK_ICON).setPackage(app.packageName), onNoApp = {
                        pendingPack = null
                        fail(R.string.icon_pack_missing)
                    })
                }, tinted = false) {
                    val bitmap = remember(app) { app.icon.toBitmap(144, 144).asImageBitmap() }
                    Image(bitmap, contentDescription = null, modifier = Modifier.size(SOURCE_SIZE))
                }
            }
        }
    }
    val shown = rememberPageMessages(messages, focus, showsShared = false)
    // Over what scrolls, so it is in sight however many icon packs there are.
    val message = @Composable {
        CompositionLocalProvider(LocalPageMessages provides shown) {
            StayingMessage(Modifier.padding(start = 24.dp, end = 24.dp, bottom = NOTICE_MARGIN), bring = {}) { true }
        }
    }
    if (popup) {
        CenteredPopup(
            title = stringResource(R.string.icon_choose_from),
            onDismiss = gone,
            width = SMALL_POPUP_WIDTH,
            message = message,
            buttons = { TextButton(onClick = gone) { Text(stringResource(R.string.action_cancel)) } },
        ) { sources(focus.modifier) }
    } else {
        FullSheet(gone, sheetState) {
            // Only the sources scroll, so a message and Cancel stay in sight however many icon packs there are.
            Text(
                stringResource(R.string.icon_choose_from),
                Modifier.padding(start = 24.dp, end = 24.dp, bottom = 12.dp).asHeading(),
                style = MaterialTheme.typography.titleLarge,
            )
            message()
            FadingColumn(sheetColor(), Modifier.weight(1f, fill = false), padding = PaddingValues(start = 24.dp, end = 24.dp, bottom = BUTTON_MARGIN)) { sources(focus.modifier) }
            ButtonRow(Modifier.padding(start = 24.dp, end = 24.dp, bottom = BUTTON_MARGIN)) {
                TextButton(onClick = ::close) { Text(stringResource(R.string.action_cancel)) }
            }
        }
    }
}

@Composable
private fun Source(label: String, onClick: () -> Unit, tinted: Boolean = true, icon: @Composable () -> Unit) {
    Column(
        Modifier.width(80.dp).clip(AppShapes.MenuItem).clickable(role = Role.Button, onClick = onClick).padding(vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Surface(shape = CircleShape, color = if (tinted) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface) {
            Box(Modifier.size(SOURCE_SIZE), contentAlignment = Alignment.Center) { icon() }
        }
        Text(
            label,
            style = MaterialTheme.typography.labelLarge,
            textAlign = TextAlign.Center,
            maxLines = 2,
            modifier = Modifier.padding(top = 8.dp),
        )
    }
}

/** The launchers' request that icon packs answer with one icon (ADW, Nova and most packs). */
private const val ACTION_PICK_ICON = "org.adw.launcher.icons.ACTION_PICK_ICON"

private val SOURCE_SIZE = 56.dp

/** Installed icon packs (R10.2): apps that answer [ACTION_PICK_ICON], with their own icon and name. */
private fun iconPacks(context: Context): List<IconPackApp> {
    val pm = context.packageManager
    return pm.queryIntentActivities(Intent(ACTION_PICK_ICON), PackageManager.ResolveInfoFlags.of(0))
        .distinctBy { it.activityInfo.packageName }
        .map { IconPackApp(it.activityInfo.packageName, it.loadLabel(pm).toString(), it.loadIcon(pm)) }
        .sortedBy { it.label.lowercase() }
}

/** The largest image file read for an icon; a bigger one is refused rather than read into memory. */
private const val MAX_IMAGE_BYTES = 20 * 1024 * 1024

/** A picked image as a centered square PNG, or null when it can't be read or is over [MAX_IMAGE_BYTES]. */
private fun readSquare(context: Context, uri: Uri): ByteArray? = try {
    context.contentResolver.openInputStream(uri)?.use { input ->
        input.readNBytes(MAX_IMAGE_BYTES + 1).takeIf { it.size <= MAX_IMAGE_BYTES }
    }?.let { IconImages.squarePng(it) }
} catch (_: IOException) {
    null
} catch (_: IconException) {
    null
} catch (_: SecurityException) {
    null
}

/**
 * The icon the pack [packPackage] handed back, as a square PNG, or null when it can't be read: a bitmap
 * in the "icon" extra, or an image URI. The pack is another app, so only content URIs served by the
 * pack itself are read: a file URI, or another app's or Shrimpl's own provider, would be opened with
 * Shrimpl's access (android-intent-security skill).
 */
private fun packIcon(context: Context, data: Intent, packPackage: String): ByteArray? {
    IntentCompat.getParcelableExtra(data, "icon", Bitmap::class.java)?.let { bitmap ->
        return try {
            IconImages.squarePng(bitmap)
        } catch (_: IconException) {
            null
        }
    }
    val uri = data.data?.takeIf { it.scheme == ContentResolver.SCHEME_CONTENT } ?: return null
    val owner = uri.authority?.let { context.packageManager.resolveContentProvider(it, PackageManager.ComponentInfoFlags.of(0)) }
    return if (owner?.packageName == packPackage) readSquare(context, uri) else null
}
