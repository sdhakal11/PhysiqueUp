# PhysiqueUp (personal Android workout app, called Ironframe up to 2.0)
The package stays `app.ironframe` and backups keep the "ironframe" marker. Changing either would break updates or old backups.

![Settings and Home](docs/screenshot.png)

Log lifts, watch a body model change color as muscles get trained, and see steps, calories, sleep and heart rate from Health Connect. Kotlin, Jetpack Compose and SQLite. No login and no internet permission.

Build: set `sdk.dir` in `local.properties`, then `./gradlew assembleRelease` (JDK 21, Android SDK 36). Tests: `./gradlew testDebugUnitTest`.
- The signing key is not in this repository. Put the `signing/` folder (`ironframe.p12` and `signing.properties`) in the project root to build updates. Without it the release APK is unsigned.
- Raise `versionCode` in `app/build.gradle.kts` for every new APK, and always sign with the same key, or the update won't install over the old one and history is lost.
- Data files in `app/src/main/assets/data` are the research data, with the drawings toned by `tools/recolor.py`. The color ramp in MODEL.md is no longer used; `Palette.kt` computes one (`BodyColors`): the darkest shade of X, X at 50, Y at 100.
- `Engine.kt` ports `docs/MODEL.md`; `EngineTest` checks it against `model-test-vectors.json`. `FlowTest.kt` drives the screens and writes pictures to `app/build/shots`.
- Two small differences from MODEL.md: a starting level holds until two weeks after setup even if older workouts are back-dated, and a record must beat the old best by 0.05% so kg/lb rounding can't fake one.
- `Steps.kt` holds the step score, `Calories.kt` the calorie estimates with their formulas, `Activity.kt` reads Health Connect (steps, exercises, exercise calories, heart rate, sleep), `AutoBackup.kt` rewrites the backup file the user picked after every change, and once per opening after the health sync (`syncWhileOpen`).
- Font: Samsung's One UI Sans is read from the phone (`/system/fonts/OneUISans-VF.ttf`) because it isn't licensed for bundling. Other phones fall back to their system font.
- Look: `Palette.kt` derives every color from one pick (OKLCH, kept readable), `Theme.kt` has the glass cards and text styles, `ColorPicker.kt` the picker.
- Live blur is only on the tab bar and status bar (Haze 1.7.2; 2.x needs a newer Compose and SDK). Cards are a tint over a still glow, which costs nothing.
- Motion: `Motion.kt` turns Apple's spring duration and bounce into Compose springs. Page and tab moves and back swipes are in `Root` in `MainActivity.kt`, and so is the tab bar you can slide along (`NavBar`).
- Battery: `AppModel.syncWhileOpen` is the only repeating work, and it is cancelled when the app leaves the screen. No services, workers or endless animations.
- The logo is an original design (`tools/logo.svg`).
