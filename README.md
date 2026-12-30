# Cookidon't

Alternative to the official Cookidoo grocery shopping feature, synced with your Cookidoo account. No more being annoyed at the app giving you the same ingredient as multiple items in the checklist.

- **One line per ingredient.** Amounts from different recipes are added up, and "½ lemon" plus "zest of 1½ lemons" is one lemon. 
- **By category or by recipe,** as in Cookidoo. By recipe, a tick only counts for that recipe.
- **With Cookidoo's pictures** of recipes and ingredients, loaded from Cookidoo and kept on the phone for when you have no signal.
- **Add your own items** with the + button; they appear in Cookidoo too. While you type, the app suggests Cookidoo's own ingredients, also offline. What it recognises goes to its aisle, or joins the line of a recipe that needs it. An amount can go in brackets: "Milk (2 l)". Press and hold an item to correct or delete it.
- **Works offline.** Ticks, additions, corrections and deletions made without a signal are queued and sent to Cookidoo later, even if the app is closed.
- **Sorted by aisle,** each with its own colour. What you tick moves to the basket at the bottom, the last thing first.
- **Light and dark,** or whatever your phone does.
- **In English, German or Italian,** ingredients included, whatever language the recipe is in. German follows your country: Marillen in Austria, Aprikosen in Germany.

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

## Ingredient names

`app/src/main/resources/ingredients.tsv` holds what each ingredient is called and which aisle Cookidoo puts it in. English is Cookidoo's standard name; German and Italian are the wording its recipes use most, plus some translations from `tools/translated.tsv` where recipes had none. Austrian and Swiss names come from recipes published only there. `families.tsv`, written by hand, has the titles for ingredients that come in several kinds, such as raw and cooked prawns. To correct a name, edit the file, or `OVERRIDES` in `tools/vocabulary.py`, which writes it:

```bash
python3 tools/vocabulary.py some-cache-folder
```

Cookidoo keeps only the text of the items you add, so the app recognises them by name: one written exactly as in the table, in any of the languages, is that ingredient.

When a planned recipe has an ingredient that is missing from the table, or has no German or Italian name there, the app opens that recipe's page once and remembers the standard English name, the name in the recipe's language and the aisle. From then on it suggests and recognises that ingredient too. This stays on the phone and never replaces what the table says. Until there is a name in your language you see the English one, or the recipe's wording.

## Test without a real account

A pretend Cookidoo runs on your computer. The debug app installs next to the real one and, with `-Pfake`, talks to it from the emulator:

```bash
python3 fake/server.py
./gradlew installDebug -Pfake
```

## Thanks

The endpoints and the sign-in flow were worked out by [cookidoo-api](https://github.com/miaucl/cookidoo-api).

## Licence

[MIT](LICENSE). The fonts, Sofia Sans and Hanken Grotesk, are under the SIL Open Font License, see [licences](licences).
