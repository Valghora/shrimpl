package com.valghora.shrimpl.webapp

import android.animation.ValueAnimator
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Outline
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.widget.FrameLayout
import android.widget.LinearLayout
import androidx.activity.BackEventCompat
import androidx.activity.ComponentDialog
import androidx.activity.OnBackPressedCallback
import androidx.annotation.AttrRes
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.core.graphics.drawable.toDrawable
import androidx.core.view.ViewCompat
import androidx.core.view.isInvisible
import androidx.core.view.updatePadding
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.bottomsheet.BottomSheetDragHandleView
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.shape.MaterialShapeDrawable
import com.valghora.shrimpl.core.OptionsLayout
import com.valghora.shrimpl.core.records.AppBackup
import com.valghora.shrimpl.webapp.OptionRows.dp

/** What the steps of [BackupWindow] do (docs/TEMPLATE_SPEC.md T5.14). */
interface BackupActions {
    val appName: String

    /** Whether the Shrimpl that built this app is installed; it has the list of the apps and its own settings, and rebuilds. */
    val shrimplInstalled: Boolean

    /** Asks where to save this app's settings, and saves them there. */
    fun saveThisApp()

    /** Asks for a backup file, and shows what can be done with it. */
    fun openForThisApp()

    /** Opens Shrimpl to back up or to [restore] any of its apps, or with [itsOwn] its own settings. */
    fun openInShrimpl(restore: Boolean, itsOwn: Boolean)

    /** Takes the settings in [backup], then asks Shrimpl to [rebuild] the app if any of them needs it. */
    fun restore(backup: AppBackup, rebuild: Boolean)
}

/** A step of [BackupWindow]; each but the first has a back arrow to the one [before] it. */
sealed interface BackupStep {
    val before: BackupStep?

    data object Start : BackupStep {
        override val before = null
    }

    /** What to back up. */
    data object Backup : BackupStep {
        override val before = Start
    }

    /** What to restore, with what was wrong with the file picked for this one, if any. */
    data class Restore(val error: String? = null) : BackupStep {
        override val before = Start
    }

    /** What to do with the settings in [backup]. */
    data class Choose(val backup: AppBackup) : BackupStep {
        override val before = Restore()
    }
}

/**
 * Back up or restore (docs/TEMPLATE_SPEC.md T5.14): a step at a time, each two or three cards to choose
 * from, in a bottom sheet where App options fills the window and in a popup elsewhere. Every step has the same
 * height, that of the tallest at this width and text size (docs/WINDOW_SIZES.md). The steps slide as App options'
 * pages do ([PageSlide]), over Cancel and the sheet's handle, which stay. [onDismiss] runs once it closed.
 */
class BackupWindow(private val context: Context, private val actions: BackupActions, private var step: BackupStep, private val onDismiss: () -> Unit) {
    private val inSheet = OptionsLayout.of(context.resources.configuration.screenWidthDp, context.resources.configuration.screenHeightDp) == OptionsLayout.FULL_WINDOW

    /** The steps' pages over each other, a later step over an earlier one. One shows, but all of them set the height. */
    private val pages = FrameLayout(context)
    private val dialog: ComponentDialog = if (inSheet) sheet() else popup()

    /** The turn between two steps, while it plays or the back gesture holds it. */
    private var slide: PageSlide? = null

    /** Whether [slide] goes a step back and is the back gesture's to move, not playing yet. */
    private var returning = false

    private val back = object : OnBackPressedCallback(false) {
        override fun handleOnBackPressed() {
            step.before?.let(::show)
        }

        override fun handleOnBackStarted(backEvent: BackEventCompat) {
            if (!ValueAnimator.areAnimatorsEnabled()) return
            slide = step.before?.let(::turnTo)
            returning = slide != null
        }

        override fun handleOnBackProgressed(backEvent: BackEventCompat) {
            if (returning) slide?.seek(backEvent.progress)
        }

        override fun handleOnBackCancelled() {
            if (returning) slide?.undo()
            returning = false
        }
    }

    /** The step showing, for the window that replaces this one when the app's window changes. */
    val current: BackupStep get() = step

    fun open() {
        dialog.onBackPressedDispatcher.addCallback(dialog, back)
        dialog.setOnDismissListener { onDismiss() }
        for (each in listOf(BackupStep.Start, BackupStep.Backup, step as? BackupStep.Restore ?: BackupStep.Restore(), step as? BackupStep.Choose ?: BackupStep.Choose(AppBackup("")))) {
            pages.addView(page(each).apply { isInvisible = each != step })
        }
        if (!pages.isInTouchMode) pages.getChildAt(step.place).requestFocus()
        dialog.show()
        if (!inSheet) OptionDialogs.fit(dialog, POPUP_WIDTH_DP)
        // The sheet listens for Back from when it is in its window, and whoever listened last goes first.
        back.isEnabled = false
        dialog.window?.decorView?.post { back.isEnabled = step.before != null }
    }

    fun dismiss() = dialog.dismiss()

    /** Closes this without [onDismiss], for a window that takes its place. */
    fun replace() {
        dialog.setOnDismissListener(null)
        dialog.dismiss()
    }

    /** Where the page of a step is in [pages]. */
    private val BackupStep.place: Int
        get() = when (this) {
            BackupStep.Start -> 0
            BackupStep.Backup -> 1
            is BackupStep.Restore -> 2
            is BackupStep.Choose -> 3
        }

    /** Slides to [next], a step on or back. */
    private fun show(next: BackupStep) {
        // A second click on a page that is leaving.
        if (next.before != step && step.before != next) return
        val turn = slide?.takeIf { returning } ?: turnTo(next)
        returning = false
        slide = turn
        step = next
        back.isEnabled = next.before != null
        if (!pages.isInTouchMode) pages.getChildAt(next.place).requestFocus()
        turn.play()
    }

    /** Readies the turn from the step showing to [next], without playing it. */
    private fun turnTo(next: BackupStep): PageSlide {
        // Ended first, so the turn starts from pages at rest.
        slide?.finish()
        val leaving = pages.getChildAt(step.place)
        // Anew, since what a step says changes: a file that was wrong is forgotten a step later.
        val arriving = page(next)
        pages.removeViewAt(next.place)
        pages.addView(arriving, next.place)
        val closing = step.before == next
        val (over, under) = if (closing) leaving to arriving else arriving to leaving
        return PageSlide(over, under, closing) { open -> (if (open) under else over).isInvisible = true }
    }

    private fun page(step: BackupStep): View {
        val needsShrimpl = context.getString(R.string.rebuild_needs_shrimpl).takeIf { !actions.shrimplInstalled }
        fun inShrimpl(@DrawableRes icon: Int, @StringRes title: Int, restore: Boolean, itsOwn: Boolean) =
            row(icon, title, error = needsShrimpl, enabled = needsShrimpl == null, end = R.drawable.ic_menu_open_link) { close { actions.openInShrimpl(restore, itsOwn) } }
        fun which(restore: Boolean, error: String?, onThisApp: () -> Unit) = arrayOf(
            row(R.drawable.ic_section_window, R.string.backup_this_app, error = error, end = R.drawable.ic_chevron_right) { close(onThisApp) },
            inShrimpl(R.drawable.ic_backup_apps, R.string.backup_multiple_apps, restore, itsOwn = false),
            inShrimpl(R.drawable.ic_backup_shrimpl, R.string.backup_shrimpl, restore, itsOwn = true),
        )
        return when (step) {
            BackupStep.Start -> page(
                step, context.getString(R.string.backup_title),
                row(R.drawable.ic_backup_save, R.string.backup_save, end = R.drawable.ic_chevron_right) { show(BackupStep.Backup) },
                row(R.drawable.ic_backup_restore, R.string.backup_restore, end = R.drawable.ic_chevron_right) { show(BackupStep.Restore()) },
            )
            BackupStep.Backup -> page(step, context.getString(R.string.backup_save), *which(restore = false, error = null, actions::saveThisApp))
            is BackupStep.Restore -> page(step, context.getString(R.string.backup_restore), *which(restore = true, step.error, actions::openForThisApp))
            is BackupStep.Choose -> page(
                step, context.getString(R.string.backup_restore_named, actions.appName),
                row(R.drawable.ic_backup_import, R.string.backup_import, context.getString(R.string.backup_import_detail)) { close { actions.restore(step.backup, rebuild = false) } },
                // Why it can't be chosen takes the place of what it does.
                row(R.drawable.ic_backup_rebuild, R.string.backup_rebuild, if (needsShrimpl == null) context.getString(R.string.backup_rebuild_detail) else "", needsShrimpl, needsShrimpl == null) {
                    close { actions.restore(step.backup, rebuild = true) }
                },
            )
        }
    }

    /** Closes, then runs [action], whose file picker or page takes this one's place. */
    private fun close(action: () -> Unit) {
        dismiss()
        action()
    }

    private fun row(
        @DrawableRes icon: Int,
        @StringRes title: Int,
        description: String = "",
        error: String? = null,
        enabled: Boolean = true,
        @DrawableRes end: Int? = null,
        onClick: () -> Unit,
    ): View = OptionRows.actionRow(context, icon, OptionLabel(context.getString(title), description, enabled = enabled, error = error), end, onClick)

    /** [title], a heading, after a back arrow where [step] has one, over its [rows]. */
    private fun page(step: BackupStep, title: String, vararg rows: View): View = LinearLayout(context).apply {
        val side = dp(context, if (inSheet) SHEET_SIDE_DP else POPUP_SIDE_DP)
        orientation = LinearLayout.VERTICAL
        background = OptionRows.color(context, CONTAINER).toDrawable()
        ViewCompat.setAccessibilityPaneTitle(this, title)
        addView(
            LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                step.before?.let { before ->
                    addView(
                        OptionRows.iconButton(context, R.drawable.ic_arrow_back, R.string.action_back).apply { setOnClickListener { show(before) } },
                        LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginEnd = dp(context, 4) },
                    )
                }
                val size = if (inSheet) com.google.android.material.R.attr.textAppearanceTitleLarge else com.google.android.material.R.attr.textAppearanceHeadlineSmall
                addView(OptionRows.text(context, title, size).apply { ViewCompat.setAccessibilityHeading(this, true) })
                minimumHeight = dp(context, 48)
            },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                // The arrow is 12 dp inside its button and starts where a title would. The page is as wide as the
                // window for this: a button past its parent's edge is cut off there and takes no clicks.
                marginStart = dp(context, TITLE_START_DP - if (step.before != null) ICON_INSET_DP else 0)
                marginEnd = side
                bottomMargin = dp(context, 8)
            },
        )
        addView(OptionRows.ItemGroup(context).apply {
            rows.forEach(::addView)
            OptionRows.shapeItems(this, ITEMS, options = true)
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            setMargins(side, 0, side, 0)
        })
    }

    // ----- The sheet and the popup -----

    private fun sheet(): ComponentDialog = BottomSheetDialog(context).apply {
        setContentView(LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            addView(BottomSheetDragHandleView(context).apply { updatePadding(top = dp(context, HANDLE_ROOM_DP), bottom = dp(context, HANDLE_ROOM_DP)) }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            addPages()
            addCancel(SHEET_SIDE_DP)
            updatePadding(bottom = dp(context, SHEET_BOTTOM_DP))
        })
        behavior.skipCollapsed = true
        behavior.state = BottomSheetBehavior.STATE_EXPANDED
        // Material's sheets are a shade lower than Shrimpl's (docs/SHRIMPL_SPEC.md R1.3).
        findViewById<View>(com.google.android.material.R.id.design_bottom_sheet)?.backgroundTintList =
            ColorStateList.valueOf(OptionRows.color(context, CONTAINER))
    }

    /** The pages, which scroll where the window is too short for them, over Cancel, which stays (docs/SHRIMPL_SPEC.md R1.3). */
    private fun LinearLayout.addPages() = addView(
        FadingScroll(context).apply {
            isFillViewport = true
            addView(pages)
            pages.updatePadding(bottom = dp(context, 16))
        },
        LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
    )

    /** Cancel at the bottom end, in the same place at every step, its touch target ending where the rows do. */
    private fun LinearLayout.addCancel(sideDp: Int) = addView(
        MaterialButton(context, null, androidx.appcompat.R.attr.borderlessButtonStyle).apply {
            setText(R.string.action_cancel)
            // Material's least width would hold so short a word away from the edge.
            minWidth = 0
            minimumWidth = 0
            setOnClickListener { dismiss() }
        },
        LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            gravity = Gravity.END
            marginEnd = dp(context, sideDp)
        },
    )

    private fun popup(): ComponentDialog {
        val content = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            minimumHeight = dp(context, POPUP_HEIGHT_DP)
            setPadding(0, dp(context, 16), 0, dp(context, POPUP_BOTTOM_DP))
            addPages()
            addCancel(POPUP_SIDE_DP)
            // The pages' own color would show past the popup's round corners.
            outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(view: View, outline: Outline) = outline.setRoundRect(0, 0, view.width, view.height, dp(context, POPUP_RADIUS_DP).toFloat())
            }
            clipToOutline = true
        }
        return MaterialAlertDialogBuilder(context).setView(content).apply {
            // Material's dialogs are a shade higher than Shrimpl's popups.
            (background as? MaterialShapeDrawable)?.fillColor = ColorStateList.valueOf(OptionRows.color(context, CONTAINER))
        }.create()
    }

    private companion object {
        /** The color of the sheet or the popup, which also hides the step under the one that slides, and of the rows in it. */
        @AttrRes
        val CONTAINER = com.google.android.material.R.attr.colorSurfaceContainer

        @AttrRes
        val ITEMS = com.google.android.material.R.attr.colorSurfaceContainerHigh

        /** The popup's least height, which every step fits at the usual text size. */
        const val POPUP_HEIGHT_DP = 393
        const val POPUP_WIDTH_DP = 480
        const val POPUP_BOTTOM_DP = 24

        /** The corners of Material's dialogs. */
        const val POPUP_RADIUS_DP = 28

        /**
         * The space beside the rows: a dialog's, and that of Shrimpl's sheets whose rows are cards
         * (docs/SHRIMPL_SPEC.md R1.3).
         */
        const val POPUP_SIDE_DP = 24
        const val SHEET_SIDE_DP = 16

        /** Over and under Material's handle, as in Shrimpl's sheets. */
        const val HANDLE_ROOM_DP = 22

        /** Under Cancel in the sheet, as under every sheet's buttons. */
        const val SHEET_BOTTOM_DP = 16

        /** The title, or the arrow before it, starts this far in from the edge of both. */
        const val TITLE_START_DP = 24

        /** From an icon button's edge to its icon. */
        const val ICON_INSET_DP = 12
    }
}
