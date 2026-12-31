# Changelog

## Unreleased

### New

- Create web apps that open in their own window without installing an app.
- Convert an app between a native app and a web app at the top of its General settings. <!-- standard -->
- Reopen web apps that a crash or an update closed.
- Arrange your apps' right-click and long-press menus, one for links, one for images and one for everything else, with Menu in the app's settings. Update your apps to get this. <!-- standard -->
- Add submenus and separators to your apps' menus. Update your apps to get this. <!-- standard -->
- Go back, forward, reload, zoom, share, print and copy the page's link from your apps' menus. Update your apps to get this. <!-- standard -->
- Turn off the icons in your apps' menus, or change the colors of their buttons. Update your apps to get this. <!-- standard -->
- Open all of an app's settings in Shrimpl with All settings in the app. Update your apps to get this. <!-- standard -->
- Restoring a backup also adds the apps this device doesn't have, with their icons.
- Migrate apps that a different Shrimpl version on this device created. <!-- standard -->
- Add installed apps that are missing from My Apps with Find installed apps in Settings. <!-- standard -->
- Add installed apps that are missing from My Apps with Find installed apps in Settings while a plugin makes apps. <!-- play -->
- See what restoring a backup will do with your apps, which are grouped by what happens to them.
- Restored settings that need a rebuild wait until you select Rebuild on the app in My Apps. <!-- standard -->
- Try again after Shrimpl closed during a build, with nothing you chose lost. <!-- standard -->
- See in My Apps which apps wait for a plugin that is missing or not allowed.
- Let Shrimpl build an app when the plugin that made it was uninstalled. <!-- standard -->
- Let another plugin make an app when the one that made it was uninstalled. <!-- play -->
- Allow plugins, separate apps that do something for Shrimpl, with the new Plugins button at the top of Settings.

### Changed

- Quick Settings, and the lists of hidden elements and menu items in Shrimpl, are larger in large windows. Update your apps to get this.
- Save, Create and the other buttons at the bottom of an app's settings are smaller, and fade in and out with the shade under them.
- An app's General settings have titles: Variant over Native app and Web app, and Identity over the name, address and domains. <!-- standard -->
- The signing key is on the page of the APK Builder, under Plugins at the top of Settings. <!-- standard -->
- What waits for you is at the top of the page or of its section, and what goes by itself is at the bottom.
- Apps ask for the camera, microphone, location and notifications again after you change their address. Update your apps to get this. <!-- standard -->
- Settings in your apps are now Quick Settings, which hold what you change most. Update your apps to get this. <!-- standard -->
- Quick Settings in your apps are tiles that show each setting at a glance. Update your apps to get this. <!-- standard -->
- Site layout and Ad blocking in Quick Settings change to their next value each time you select them. Update your apps to get this. <!-- standard -->
- Quick Settings in your apps are only as tall as they need to be, so the page stays in view. Update your apps to get this. <!-- standard -->
- Quick Settings in your apps can be dragged taller. Update your apps to get this. <!-- standard -->
- Hidden elements in your apps are now under Hidden, and open as tall as their list. Update your apps to get this. <!-- standard -->
- Back in the list of hidden elements in your apps goes back to Quick Settings. Update your apps to get this. <!-- standard -->
- The menus in your apps show more of your theme's colors. Update your apps to get this. <!-- standard -->
- Hide app banners is now only in Shrimpl, on the app's edit page. Update your apps to get this. <!-- standard -->
- Settings that turn on or off grow and shrink smoothly.
- Bottom sheets stop a little below the status bar or title bar, so the page stays in sight.

### Fixed

- Sites such as Discord no longer reject the Desktop site layout with a temporary network error. Update your apps to get this.
- The Mobile site layout presents your apps to sites the same way Chrome on Android does. Update your apps to get this.
- Fix no longer uninstalls an app whose signing key you just imported. <!-- standard -->
- An import of a signing key that is cut short no longer loses the current one. <!-- standard -->
- Import a copy of the signing key when the current one can't be read. <!-- standard -->
- Selecting Open after an app is installed or updated closes the message, so it no longer waits for you in Shrimpl. <!-- standard -->
- A file one of your apps is saving stays whole when you open another window of that app. Update your apps to get this. <!-- standard -->
- An app you closed while the screen was off no longer opens with its page partly frozen. Update your apps to get this. <!-- standard -->
- Shrimpl no longer says "Waiting for you" while Android installs an app you agreed to. <!-- standard -->
- Cancel works while Android is still installing an app. <!-- standard -->
- An app keeps your own icon when its settings can't be saved because storage is full.
- Building again after you left Android's install question open shows the new question instead of the old one, which did nothing. <!-- standard -->
- "Webpage not available" and pages without a background of their own can be read when the device or the header is dark. Update your apps to get this. <!-- standard -->
- Updating Shrimpl no longer hangs at Installing when Android's question was closed without an answer. <!-- standard -->
- The reminder to back up your signing key comes back if Shrimpl closed before you answered it. <!-- standard -->
- A check for updates that loses its connection no longer stays at "Checking…". <!-- standard -->
- Settings you change in an app are no longer lost when Android ends the app while they are open. Update your apps to get this.
- Right-clicking an app in My Apps no longer opens it as well.
- Swipe notices and messages away with two fingers on a trackpad.
- Your apps keep the settings you changed when Shrimpl is uninstalled. Update your apps to get this. <!-- standard -->

## 1.7.1

### New

- Change an app's name, address, domains, permissions and window sizes in its own Settings. Update your apps to get this.
- Changes that need a rebuild wait together in an app's Settings until you select Rebuild. Update your apps to get this.
- An app's Settings can change its header color and power settings. Update your apps to get this.
- Search an app's Settings. Update your apps to get this.
- Back up and restore an app's settings from its own Settings. Update your apps to get this.
- Back up and restore the settings of one app or several with the button at the top of Shrimpl's Settings and of an app's edit page.
- Back up and restore Shrimpl's own settings with the same button.
- Discard unsaved changes on an app's edit page with a button beside Save, or bring them back with Undo, also after leaving the page.
- Try again after Update all or Fix all builds only the apps that are left.
- Turn on Pre-release builds in Settings to have update checks include them.
- Shrimpl asks before it gets updates from GitHub, and you can opt out.
- Shrimpl leaves updates to F-Droid when F-Droid installed it.
- Press Ctrl+F to search an app's settings on its edit page and Ctrl+S to save them.
- Press Ctrl+F in an app's Settings to search them. Update your apps to get this.
- Press Enter in a dialog to select Okay.
- Press Enter in a dialog of an app's Settings to select Okay. Update your apps to get this.
- Press the Menu key or Shift+F10 on an app in My Apps to open its menu.
- Open routers and other devices at home whose certificate Android can't confirm, after a question. Update your apps to get this.

### Changed

- Short messages have a new look with an icon whose color shows whether something worked.
- Short messages in your apps match Shrimpl's. Update your apps to get this.
- A message that says something failed stays until you select Dismiss.
- Swipe any message left or right to dismiss it.
- Swipe any message in your apps left or right to dismiss it. Update your apps to get this.
- Messages and notices come and go smoothly.
- Messages in your apps come and go smoothly. Update your apps to get this.
- A message that says something failed in one of your apps stays until you select Dismiss. Update your apps to get this.
- A file one of your apps saves shows a message with Open while the app is on screen. Update your apps to get this.
- Show all again on an app's edit page shows every hidden element at once, with Undo.
- What goes wrong while you pick a custom icon is said right where you pick it.
- Hues, Grid and Slider in the color dialog are separate buttons.
- Errors have a new icon, an octagon with a cross.
- The icon of notices that ask for caution has rounded corners.
- Many of Shrimpl's icons have Material's current shapes.
- Many icons in your apps have Material's current shapes. Update your apps to get this.
- The notice of a new Shrimpl on My Apps has a blue icon, as in Settings.
- Update all and Fix all show your apps in one list with how far each one is.
- An app you update or install shows with its icon once it is done.
- Notices are neutral cards in the light and dark theme, and only the color of their icon says what they are about.
- Status badges and buttons have stronger colors in the dark theme.
- Messages and notices say the same in fewer words.
- A notice with two buttons has Dismiss first and both together at its end.
- The notification of a new Shrimpl goes away once you dismiss or start the update.
- An app always shows Shrimpl's context menu, and the setting for it is gone. Update your apps to get this.
- The permissions on an app's edit page say what they do.
- Editing an app's name, address, domains and window sizes has a new look.
- Header color changes reach an app without a rebuild. Update your apps to get this.
- Right-click or long-press anywhere in an app to get a menu with Settings. Update your apps to get this.
- App options in your apps is now called Settings and is at the bottom of the context menu. Update your apps to get this.
- An app's Settings are sorted into seven categories. Update your apps to get this.
- An app's Settings have the app's name as their title. Update your apps to get this.
- An app's Settings show their categories beside them in wide windows. Update your apps to get this.
- Pages in an app's Settings slide in and out as Shrimpl's do, following your finger on the back gesture. Update your apps to get this.
- Every setting in an app's Settings says what it does. Update your apps to get this.
- Beside the app list, pages have no X, and a back arrow shows only when there is a page to go back to.
- My Apps fades out under New app.
- Windows and dialogs with more to scroll to fade out over their buttons.
- Cancel is at the bottom while Shrimpl searches for a website.
- Choosing a custom icon has Cancel in narrow windows too.
- An app's edit page is sorted into the same seven categories as the app's own Settings, with a search over them.
- Create app groups its settings the same way.
- Resizing Shrimpl between one pane and two keeps your place on the open page.
- Create app has the same centered column as other pages, with its button at the end of it.
- Two panes show once a window is wide enough for the settings to have room.
- Settings use more of the window when Shrimpl is snapped to half the screen.
- The Changelog, App icon, build progress and custom icon choices open in centered windows beside two panes.
- Bottom sheets stop below the status bar, and short of the title bar in wide windows.
- Save is at the bottom of an app's edit page, which fades out under it.
- The Changelog and the app icon choices fade out under their buttons in narrow windows.
- An app's Settings fade out at the bottom in small windows. Update your apps to get this.
- The hint on how to open an app's Settings is at the bottom of the window. Update your apps to get this.
- The Changelog lists the last three versions.
- Shrimpl opens in a window wide enough for two panes.
- Hidden elements are in a list with an X beside each to show it again.
- Finished steps have a green check while Shrimpl searches for a website or builds an app.
- Password fields have the same rounded shape as other text fields.
- Shrimpl needs a device with a 64-bit processor.

### Fixed

- The first page after an app starts has its ads blocked too. Update your apps to get this.
- An app whose site is on your local network works on Android 17 once you allow nearby devices for it. Update your apps to get this.
- Shrimpl can search for a website on your local network on Android 17 once you allow nearby devices for it.
- Searching for a website with Enter no longer opens the tooltip of a button in the app list.
- Tooltips of the buttons at the top open below them, clear of the window's title bar.
- The address and search steps of a new app line up with its title.
- Done stays in reach when many apps fail to update.
- The text of an empty My Apps scrolls when it doesn't fit, instead of being cut off.
- The buttons shown when an app can't be built are no longer squeezed together.
- Buttons on colored messages show a background when you point at or press them.
- Buttons on colored messages no longer overlap when text is large.
- A setting changed in an app while Shrimpl rebuilds it is no longer lost.
- My Apps no longer shows every app as not installed for a moment as it opens.
- My Apps opens at the top of the list.
- Shrimpl no longer closes when a device has no app to pick files with.
- Very large photos and website icons take much less memory, and ones that would take too much are refused.
- Shrimpl no longer closes when a restored signing key can't be saved.
- An app's own Settings, menus and messages turn dark or light with the device while the app is open. Update your apps to get this.
- Screen readers say when a message is about an error.
- Screen readers say when a message in one of your apps is about an error. Update your apps to get this.
- Rebuild or Fix from the menu of an app's edit page keeps your unsaved changes.
- Create app keeps your settings when a build fails or is cancelled.
- Shrimpl keeps to the system installer you picked after you allow it to install apps.
- Cancel no longer leaves out an app that Android had already started to install.
- Fix makes sure that Shrimpl may install apps before it uninstalls anything.
- Cancelling a Fix that has already uninstalled the app says so, with Try again.
- Fix no longer fails for an app that you have uninstalled yourself.
- Cancel shows that it is waiting for Android.
- Update all and Fix all offer the system installer when Shizuku or Root can't be used.
- A message no longer covers the last settings of a page, or the one you have reached with the keyboard.
- Buttons and messages stay above the on-screen keyboard.
- Buttons no longer cover what you type on a phone held sideways.
- The keyboard scrolls long lists of apps and the Changelog.
- Dismissing a message with the keyboard keeps your place on the page.
- An app that saves a file while it is out of sight says so once you return to it. Update your apps to get this.
- Two files with the same name each get a notification in your apps. Update your apps to get this.
- One of your apps says so when reloading or closing a page cuts off a file it was saving. Update your apps to get this.
- Search in an app's Settings stays in sight on a phone held sideways. Update your apps to get this.
- Dismissing a message with the keyboard keeps your place in your apps. Update your apps to get this.
- An error in an app's Settings stays until you dismiss it, also after you close Settings. Update your apps to get this.
- Esc closes the sheets that open from the bottom in small windows.
- Screen readers say the hint on how to open an app's Settings. Update your apps to get this.
- A site whose certificate isn't valid says so instead of staying empty. Update your apps to get this.

## 1.7.0

### New

- Shrimpl has a new icon, and you can choose from 23 others under Settings, Appearance.
- A new color picker with hues, a grid of swatches and sliders replaces the 20 preset colors.
- You can set the Glyph color and Background color of a letter icon.
- Pull down at the top of a page to reload it. Update your apps to get this.

### Changed

- Done floats over the notes in the Changelog.
- Opening a version in the Changelog scrolls to its start.
- A ring in the Changelog marks changes your apps get once you update them.
- Shrimpl's bottom sheets open at full height with a handle.
- App options and Hidden elements open at full height with a handle. Update your apps to get this.
- Selecting Shrimpl's version in Settings opens the Changelog.
- The Shevery install method is now called Shizuku. <!-- standard -->
- Pages slide in and out, following your finger on the back gesture.
- Dialogs say Okay instead of OK.
- An app's power settings have their own Power section on its edit page.
- Section titles are larger and have an icon.
- App options has new switches and menus that stand out from its background. Update your apps to get this.
- Shrimpl's bottom sheets use the same colors as App options.
- Dismissing a notice slides what follows smoothly into its place.

### Fixed

- The install sheet no longer jumps while an app installs.
- The Changelog no longer stops responding or twitches after opening and closing versions.
- Dialogs in wide windows no longer blend their contents into the background.
- App options and Hidden elements no longer stretch across wide windows. Update your apps to get this.

## 1.5.9

### New

- Stay connected keeps chat apps such as Discord and Telegram going while the app is hidden. Calls and audio keep going too. Turn it on in an app's edit page and rebuild the app. The app shows a notification while it runs. Swipe it away to hide it until the app closes. Select it to turn it off for good. Pause when the screen is off decides what happens when the screen turns off or the lid closes.

### Changed

- New apps start with Hide app banners and Pause in battery saver on.
- On an app's edit page, a setting that depends on one above it stays in view but greyed out. It says what to turn on first.
- Your apps' loading bar is thicker and always stands out from the site's header. Update your apps to get this.
- The hint on how to open App options is now a card at the top of each app, with a lightbulb. It follows your device's theme. Update your apps to get this.
- Messages at the bottom of your apps are no wider than Shrimpl's and sit in the middle on wide windows. Update your apps to get this.
- The Hide element bar is no wider than those messages, and Hide is a plain text button. Smaller and Larger look like the zoom buttons in App options, and Smaller comes first. Update your apps to get this.
- Shrimpl and your apps say "long-press" for the gesture that opens a menu.
- What's new is now the Changelog. It lists the last five versions, each in its own card, with the newest open. Open it any time from Settings, under About.
- Stay connected replaces Run in background, which couldn't keep a hidden app running. Android pauses a hidden app within seconds. Apps that had Run in background on now pause when hidden.

### Fixed

- The status bar now matches dark pages such as Wikipedia's in dark mode, instead of staying white. Update your apps to get this.
- A site that loses its connection while its app is hidden reconnects as soon as you return to it. Update your apps to get this.
- Switches show their checkmark when on with a monochrome wallpaper theme.
- Hide element no longer says nothing can be hidden when you press an empty spot. It opens so you can select the part to hide. Update your apps to get this.

## 1.5.5

### New

- A thin bar along the top of your apps shows that a page is loading. Press Esc to stop it. Update your apps to get this.
- Each app tells you once how to open App options: press and hold anywhere, or right-click or press Ctrl+, with a keyboard or mouse. Update your apps to get this.
- Zoom a site in or out from App options, or with Ctrl+plus, Ctrl+minus and Ctrl+0. The whole page zooms and rearranges itself as in a desktop browser, and the app keeps your zoom. Pinch still magnifies for a moment. Update your apps to get this.
- Hide parts of a site you don't want to see: right-click or press and hold, select Hide element, then Hide. App options and the app's edit page list what you hid, so you can show it again. Update your apps to get this.

### Changed

- Your apps' App options look like the app's edit page, in two groups: Page (Site layout, Zoom, Dark mode) and Blocking (Ad blocking, Hide app banners, Hidden elements). Ad blocking is a menu, and the options have no descriptions under them. Update your apps to get this.
- Your apps' App options start with Site layout, a menu of Desktop and Mobile like the one on the app's edit page, in place of the Desktop site switch. Update your apps to get this.
- On an app's edit page, Dark mode is under Header color, in Appearance.
- Your apps' context menu has no dividers between its items. Update your apps to get this.
- Your apps' own screens, such as App options and their menus, always follow your device's light or dark theme, and Dark mode changes only the site: off shows it light and on shows it dark, whatever your device's theme. Update your apps to get this.
- Your apps' App options no longer have the context menu switch: turn Shrimpl's context menu on or off on the app's edit page. Update your apps to get this.
- With Selecting fixes first on, tapping an app that isn't installed reinstalls it.
- Searching for a site takes less time: Shrimpl reads the site's files and checks its page side by side.
- Icons of apps that aren't installed show at once when you scroll back to them, and take less memory.
- Apps that block ads read their lists once when they open, so blocking starts sooner.
- Your apps open large files from the file picker with less memory, and say so when a file to save is larger than 1 GB. Update your apps to get this.

### Fixed

- When an app can't be updated because a different Shrimpl created it, Shrimpl says so in plain words and offers Fix, in place of Android's error code.
- Tooltips of buttons at the top of a desktop window open below them instead of under the window's title bar.
- Searching for a site with Enter no longer opens the Settings button's tooltip.
- Dialogs with a text field, such as Domains, no longer change size when you select the field.
- The Hide this? bar in your apps is no wider than it needs to be on a wide window. Update your apps to get this.
- An app's edit page closes when the app is uninstalled or removed from the app list while the page is open.
- An app's edit page shows its own icon, and the new one right after you save, instead of another app's or the old one.
- Uninstalling an app from its edit page no longer closes Shrimpl when the uninstall fails, and an app kept in the list offers Reinstall.
- Searching for a site no longer hangs on a page that stays busy, and keeps no cookies or site data afterwards.
- Only Shrimpl's own update notification can start an update of Shrimpl. <!-- standard -->
- After Shrimpl is reinstalled, it asks before rebuilding an app it found but can't tell it made.
- Your apps take settings and ad blocking lists only from the Shrimpl that made them. Update your apps to get this.
- Zooming an app's text with Ctrl and a trackpad moves one step at a time instead of racing.
- Your apps no longer close when a page opens a link or starts a download they can't handle.
- The app list no longer stutters while apps build or update.
- Shrimpl no longer closes when an install, uninstall, icon pack or website redirect fails, or when its signing key can't be read; it shows what went wrong instead. <!-- standard -->

## 1.3.1

### Changed

- Shrimpl's own update offers say the update comes from GitHub. <!-- standard -->
- Shrimpl no longer checks for its own updates unless you choose how often in Settings. <!-- standard -->
- New apps block ads (Standard) and keep Dark mode off by default.

### Fixed

- App options in your apps follow your device's light or dark theme, whatever the app's Dark mode is.

## 1.2.8

### Changed

- No changes you'll notice: Shrimpl's release builds now come out the same every time, which F-Droid
  needs to offer the same app as GitHub. <!-- standard -->

## 1.2.7

### Changed

- No changes you'll notice: the release APK no longer carries a list of the libraries it was built
  with, which F-Droid needs. <!-- standard -->

## 1.2.6

### Changed

- Shrimpl can now come to F-Droid as the same signed app as on GitHub, so installs from either
  can update each other once it's listed there. <!-- standard -->

## 1.2.5

### New

- **Android 16.** Shrimpl, and the apps it makes, now run on Android 16 as well as Android 17.

### Changed

- Certificate password fields follow your device's "Show passwords" setting.

## 1.2.0

### New

- **Hide app banners.** A new switch for any web app hides the banners and popups that push the
  site's own app, such as Reddit's, and lets the page scroll again. Turn it on in App options or on
  the edit page.

### Fixed

- Web apps keep your device's Material You colors for their menus and dialogs, where 1.1.9 could turn
  them purple, also when their dark mode differs from your device's.

## 1.1.9

### New

- **App options in every web app.** Open it with Ctrl+, from the app icon's menu, or from the
  context menu, to change Ad blocking, Desktop site, Dark mode and the Shrimpl context menu without
  leaving the app. Shrimpl remembers what you choose.
- **Ad blocking.** Choose Standard or Strict for any web app. Ads and trackers are blocked, empty ad
  spaces are hidden, ad popups are closed, and most "turn off your ad blocker" messages go away.
  Shrimpl keeps the block lists up to date for you.
- **Changes without rebuilding.** Site layout, Context menu, Ad blocking, Run in background and
  Pause in battery saver now reach a web app the next time you switch to it. When a change does need
  a rebuild, Save asks first.
- **A new context menu.** Right-click or long press a link or image for a menu in your device's
  colors and style, with App options at the top. On empty space it offers App options alone.
- **Dark mode.** Any web app can show its site dark: it uses the site's own dark design where there
  is one and darkens the rest with Dark Reader. It follows your device's theme until you change it,
  on the edit page or in App options.
- **What's new.** After an update, Shrimpl shows what changed, once.

### Changed

- Web apps use your device's Material You colors for their menus and dialogs.
- Uninstalling asks once, and lets you keep the app in Shrimpl's list to reinstall later.
- "Link and image menu" is now called Context menu, and new web apps use Shrimpl's menu.
- Site layout is Desktop or Mobile. New web apps start with the one that suits your screen.
- New web apps take their header color from the site.

### Fixed

- Only Shrimpl can use its connection to Shevery. <!-- standard -->
- After Shrimpl updates, web apps are always built with the newest template.

## 1.0.9

- Initial release
