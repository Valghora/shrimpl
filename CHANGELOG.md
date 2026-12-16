# What's new in Shrimpl

## Unreleased

### Changed

- Apps that block ads read their lists once when they open, so blocking starts sooner.

### Fixed

- Searching for a site no longer hangs on a page that stays busy, and keeps no cookies or site data afterwards.
- Only Shrimpl's own update notification can start an update of Shrimpl.
- After Shrimpl is reinstalled, it asks before rebuilding an app it found but can't tell it made.
- Your apps take settings and ad blocking lists only from the Shrimpl that made them. Update your apps to get this.
- Zooming an app's text with Ctrl and a trackpad moves one step at a time instead of racing.
- Your apps no longer close when a page opens a link or starts a download they can't handle.
- The app list no longer stutters while apps build or update.
- Shrimpl no longer closes when an install, uninstall, icon pack or website redirect fails, or when its signing key can't be read; it shows what went wrong instead.

## 1.3.1

### Changed

- Shrimpl's own update offers say the update comes from GitHub.
- Shrimpl no longer checks for its own updates unless you choose how often in Settings.
- New apps block ads (Standard) and keep Dark mode off by default.

### Fixed

- App options in your apps follow your device's light or dark theme, whatever the app's Dark mode is.

## 1.2.8

### New

- **Android 16.** Shrimpl, and the apps it makes, now run on Android 16 as well as Android 17.

### Changed

- Shrimpl can now come to F-Droid as the same signed app as on GitHub, so installs from either
  can update each other once it's listed there.
- Certificate password fields follow your device's "Show passwords" setting.

## 1.2.7

### New

- **Android 16.** Shrimpl, and the apps it makes, now run on Android 16 as well as Android 17.

### Changed

- Shrimpl can now come to F-Droid as the same signed app as on GitHub, so installs from either
  can update each other once it's listed there.
- Certificate password fields follow your device's "Show passwords" setting.

## 1.2.6

### New

- **Android 16.** Shrimpl, and the apps it makes, now run on Android 16 as well as Android 17.

### Changed

- Shrimpl can now come to F-Droid as the same signed app as on GitHub, so installs from either
  can update each other once it's listed there.
- Certificate password fields follow your device's "Show passwords" setting.

## 1.2.5

### New

- **Android 16.** Shrimpl, and the apps it makes, now run on Android 16 as well as Android 17.

### Changed

- Certificate password fields follow your device's "Show passwords" setting.

## 1.2.0

- Fixed an unintended bug from 1.1.9 that could turn a web app's menus and dialogs purple instead of
  your Material You colors.
- Added a 'Hide app banners' option to prevent users in mobile layouts from being pushed to install
  apps (e.g. Reddit, Twitter, and Instagram).
- Includes everything from 1.1.9, listed below.

### New

- **Hide app banners.** A new switch for any web app hides the banners and popups that push the
  site's own app, such as Reddit's, and lets the page scroll again. Turn it on in App options or on
  the edit page.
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

- Web apps keep your device's Material You colors when their dark mode differs from your device's.
- Only Shrimpl can use its connection to Shevery.
- After Shrimpl updates, web apps are always built with the newest template.

## 1.0.9

- Initial release
