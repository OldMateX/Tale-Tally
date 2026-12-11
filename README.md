# Tale Tally

Reading and play-time tracker with two e-ink widgets, for KOReader and Fabularium (e-ink fork).
GPL-3.0. Uses only the Android framework (no libraries). Android 9 or newer.

## Build

```powershell
.\gradlew.bat assembleDebug
adb install -r app\build\outputs\apk\debug\app-debug.apk
```

The Gradle wrapper, Gradle 9.6.0 and Android Gradle plugin 9.5.3 are the same as Yagni Launcher's.
If Gradle reports "Inconsistent JVM-target compatibility" between Java and Kotlin, add this to `app/build.gradle.kts`
(and `import org.jetbrains.kotlin.gradle.dsl.JvmTarget` at the top) and tell me:

```kotlin
kotlin { compilerOptions { jvmTarget.set(JvmTarget.JVM_11) } }
```

## First run

1. Open Tale Tally and tap **Allow file access** (Android 11+: "All files access").
2. Check the three folders (defaults: `koreader`, `Books`, `Fabularium-Eink` on internal storage) and tap **Refresh now**.
3. Add the widgets **Front book** and **Front game** from Yagni's widget picker (resize to taste; the type sizes
   suit a widget about 8 grid cells of 70dp wide or more).

Tale Tally's own database is `Documents/TaleTally/taletally.sqlite3` (plain rollback journal, safe to copy).

## What it reads (never changes)

- KOReader: `koreader/settings/statistics.sqlite3` (copied with its `-wal` and `-shm` files first),
  and each book's `.sdr` folder: `metadata.*.lua`, `custom_metadata.lua` (your edits in KOReader's book information
  win over the book file's own), and `custom_cover.*` if you set a cover in KOReader.
- Fabularium: `statistics.sqlite3` in its folder, and `GameData/<game>/info.ini` `[metadata]` and `cover.png`.

## Widget taps

- Game: opens that exact game (`PlayGameActivity` with the `...IFID` extra).
- Book: asks KOReader to open that file; if refused, just opens KOReader.

## Fabularium: one small change for instant widget updates

Fabularium's session-ended broadcast is implicit, and Android does not deliver implicit broadcasts to an app that is
not running. In `StatsDb.notifyUpdated()` send it to this package explicitly:

```java
mContext.sendBroadcast(new android.content.Intent(ACTION_STATS_UPDATED)
        .setPackage("io.github.oldmatex.taletally")
        .putExtra("ifid", info.get(GameInfoFile.GAME, "ifid")));
```

Without it the widgets still refresh every 30 minutes and whenever you open Tale Tally.
