package com.example.app.ui.design

import androidx.compose.ui.unit.dp

// Every size of the design standard, once. The names are the ones in the skill's tables
// (references/size-shape-type.md and references/layout.md), which also say why each has its value.

/** The spacing scale. A gap that isn't one of these is in [Sizes] under its own name. */
object Space {
    val space4 = 4.dp
    val space8 = 8.dp
    val space12 = 12.dp
    val space16 = 16.dp
    val space24 = 24.dp
    val space32 = 32.dp
}

/** Sizes with a role: where the layout changes, the panes, popups and the parts of a screen. */
object Sizes {
    // Where the layout changes (see WindowSize.kt)
    val mediumWidth = 600.dp
    val twoPaneFillingWidth = 840.dp
    val twoPaneSharingWidth = 1200.dp
    val extraLargeWidth = 1600.dp
    val popupMinHeight = 480.dp

    // Panes and pages
    val listPane = 412.dp
    val wideListPane = 540.dp
    val paneGap = 24.dp
    val paneMargin = 16.dp
    val paneTopMargin = 8.dp
    val columnBesideList = 720.dp
    val columnOnePane = 924.dp
    val columnMin = 360.dp
    val columnSide = 24.dp
    val pageMargin = 16.dp
    val pageEnd = 32.dp
    val topBar = 64.dp
    val titleCollapse = 56.dp
    val titleInset = 4.dp

    // Sheets, popups, dialogs and messages
    val sheetTopGap = 56.dp
    val sheetTopGapSmall = 24.dp
    val sheetMax = 640.dp
    val popupWidth = 720.dp
    val smallPopupWidth = 480.dp
    val popupMaxHeight = 800.dp
    val popupMargin = 56.dp
    val dialogWidth = 560.dp
    val dialogMargin = 24.dp
    val messageWidth = 600.dp
    val messageMargin = 16.dp

    // Buttons
    val touchTarget = 48.dp
    val mainButton = 56.dp
    val mainButtonStart = 16.dp
    val mainButtonEnd = 20.dp
    val mainButtonShadow = 3.dp
    val mainButtonFade = 56.dp
    val actionButton = 40.dp
    val actionButtonEnd = 24.dp
    val buttonFade = 40.dp
    /** Free at the end of a page that can have action buttons: the fade, a button's touch target and the space under it. */
    val actionRoom = 104.dp
    val floatsFrom = 320.dp
    val buttonMargin = 16.dp
    val buttonGap = 8.dp

    // Settings, fields and menus
    val setting = 72.dp
    val settingSide = 20.dp
    val settingVertical = 14.dp
    val itemGap = 3.dp
    val textToControl = 24.dp
    val choiceValue = 160.dp
    val iconToText = 16.dp
    val titleToSummary = 2.dp
    val sectionTop = 24.dp
    val sectionBottom = 12.dp
    val sectionIconGap = 10.dp
    val field = 56.dp
    val fieldEdge = 2.dp
    val areaOutline = 2.dp
    val areaOutlineSide = 10.dp
    val areaOutlineRoom = 6.dp
    val areaOutlineCorner = 26.dp
    val menuShadow = 8.dp
    val menuItemInset = 6.dp

    // Notices and messages
    val card = 56.dp
    val cardSide = 16.dp
    val cardGap = 12.dp
    val cardVertical = 12.dp
    val cardTextTop = 3.dp
    val cardIconDrop = 1.dp
    val cardButtonsEnd = 16.dp
    val cardButtonGap = 16.dp
    val cardButtonGapTwoPanes = 24.dp

    // Rows, tiles, icons and badges
    val row = 72.dp
    val rowIcon = 48.dp
    val tileIcon = 56.dp
    val tileMin = 100.dp
    val tileMinMedium = 118.dp
    val tileInset = 12.dp
    val icon = 24.dp
    val smallIcon = 18.dp
    val badge = 28.dp
    val badgeRing = 2.dp
    val badgeSymbol = 16.dp
    val badgeOverhang = 7.dp
    val choiceIcon = 56.dp
    val choiceRing = 72.dp
    val choiceCell = 80.dp
    val choiceRingLine = 3.dp

    // Progress
    val spinner = 24.dp
    val spinnerLine = 3.dp
    val smallSpinner = 18.dp
    val smallSpinnerLine = 2.dp
    val stepGap = 12.dp
}
