// Same Android Gradle plugin version as the Yagni Launcher build (Gradle 9.6.0 wrapper copied from it too).
// AGP 9 has Kotlin built in, so no separate Kotlin plugin is applied.
plugins {
    id("com.android.application") version "9.5.3" apply false
}
