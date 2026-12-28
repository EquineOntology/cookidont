# Cookidon't

Alternative to the official Cookidoo grocery shopping feature, synced with your Cookidoo account. No more being annoyed at the app giving you the same ingredient as multiple items in the checklist.

- **One line per ingredient.** Amounts from different recipes are added up, and "½ lemon" plus "zest of 1½ lemons" is one lemon. 
- **Works offline.** Ticks made without a signal are queued and sent to Cookidoo later, even if the app is closed.
- **Sorted by aisle,** with things you always have at home moved to the bottom. 

It signs in on Cookidoo's own page and talks to Cookidoo directly from the phone. There is no server in between, and the sign-in tokens stay on the device, encrypted.

> Unofficial, and not affiliated with or endorsed by Vorwerk. It uses an undocumented API that can change without notice. You need your own Cookidoo account.

## Build and install

You need JDK 21, the Android SDK, and a phone with Android 10 or later.

```bash
./gradlew testDebugUnitTest assembleRelease
adb install -r app/build/outputs/apk/release/app-release.apk
```

The release build is signed with your local debug key (`~/.android/debug.keystore`). Android only accepts updates signed with the same key, so keep it.

The app uses the Austrian site, `cookidoo.at`. For another country, change `site` in `app/build.gradle.kts`, and `LANGUAGE` and `market` in `data/Cookidoo.kt`.
I live in Austria so only Austria has been tested, at least for now.

## Test without a real account

A pretend Cookidoo runs on your computer. The debug app installs next to the real one and, with `-Pfake`, talks to it from the emulator:

```bash
python3 fake/server.py
./gradlew installDebug -Pfake
```

## Thanks

The endpoints and the sign-in flow were worked out by [cookidoo-api](https://github.com/miaucl/cookidoo-api).

## Licence

[MIT](LICENSE)
