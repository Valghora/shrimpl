package com.example.app.ui.design

import android.app.Activity
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.Dp

/** The four sizes the design standard lays out for (the skill's references/layout.md). S and M have one pane, L and XL two. */
enum class WindowSize(val twoPanes: Boolean) {
    S(false),
    M(false),
    L(true),
    XL(true),
}

/**
 * The size of a window [width] wide. [sharesScreen]: it is snapped, in split screen or a desktop window
 * ([Activity.isInMultiWindowMode]), and needs more width for two panes than one that fills the screen.
 * [separatingHinge]: a hinge from top to bottom splits it (Jetpack WindowManager's FoldingFeature, isSeparating and VERTICAL),
 * which always gives two panes.
 */
fun windowSize(width: Dp, sharesScreen: Boolean, separatingHinge: Boolean = false): WindowSize {
    val twoPanes = separatingHinge || width >= if (sharesScreen) Sizes.twoPaneSharingWidth else Sizes.twoPaneFillingWidth
    return when {
        twoPanes && width >= Sizes.extraLargeWidth -> WindowSize.XL
        twoPanes -> WindowSize.L
        width >= Sizes.mediumWidth -> WindowSize.M
        else -> WindowSize.S
    }
}

/** Whether what covers a page is a popup rather than a bottom sheet: with two panes, unless the window is too short. */
fun showsPopups(size: WindowSize, height: Dp): Boolean = size.twoPanes && height >= Sizes.popupMinHeight

/** How far a full-height sheet stops below the status or title bar. */
fun sheetTopGap(width: Dp, height: Dp): Dp = when {
    height < Sizes.popupMinHeight -> Dp(0f)
    width >= Sizes.mediumWidth -> Sizes.sheetTopGap
    else -> Sizes.sheetTopGapSmall
}

/** The window's width and height. */
@Composable
fun windowWidth(): Dp = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.width.toDp() }

@Composable
fun windowHeight(): Dp = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.height.toDp() }
