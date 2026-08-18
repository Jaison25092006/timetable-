// Top-level build file. Plugin versions are declared here once and applied in :app.
plugins {
    id("com.android.application") version "9.3.0" apply false
    id("org.jetbrains.kotlin.android") version "2.2.10" apply false
    id("org.jetbrains.kotlin.plugin.compose") version "2.2.10" apply false
    // Must track the Kotlin version exactly: <kotlin>-<ksp> .
    id("com.google.devtools.ksp") version "2.2.10-2.0.2" apply false
}
