# Android developer verification

As last checked in December 2026. Dates, scope and limits have changed several times: read
https://developer.android.com/developer-verification before relying on any of this.

## The rollout

- Apps installed on certified Android devices (Android 8 and later) must be registered by a verified
  developer, including apps distributed outside Play.
- The first phase began on 30 September 2026 in Brazil, Indonesia, Singapore and Thailand. It covered
  installs from seven participating stores (Google Play, Galaxy Store, HONOR App Market, OPPO App
  Market, Palm Store, vivo V-Appstore and Xiaomi GetApps): an unregistered app can't be installed or
  updated from them there. Sideloading and other stores were unchanged in that phase.
- Google plans to roll it out worldwide and to all installation sources during 2027.

## Exemptions and ways around it

- Installs over ADB are exempt, with no waiting period.
- Users can still install unregistered apps after a one-time "advanced flow" in Developer options
  (a restart and a waiting period, then installs show a warning).
- A free limited-distribution account, without government ID, lets a developer share an app with a
  small number of devices.

## Registering

- A Play Console account covers registration for Play and non-Play distribution. A developer who ships
  only outside Play uses the Android Developer Console (a one-time fee for full distribution).
- Each application ID is registered with its signing key; a second ID is a second registration.

## What to check when the app installs other apps

App stores, app builders and updaters for other packages install packages that may not be
registered. Before enforcement reaches all installation sources, find out from Google's guidance for
distributors and app stores how such installs will be treated, and what the app's users will need to
do (for example the advanced flow).
