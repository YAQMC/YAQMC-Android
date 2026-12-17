// AGP 9.5.3 bundles Kotlin 2.2.10; the Lyricon provider AAR is compiled with Kotlin 2.4 metadata.
// Keep the Kotlin Gradle plugin and the Compose compiler in sync at 2.4.21.
buildscript {
    repositories {
        google()
        mavenCentral()
    }
    dependencies {
        classpath("org.jetbrains.kotlin:kotlin-gradle-plugin:2.4.21")
    }
}

plugins {
    id("com.android.application") version "9.5.3" apply false
    id("org.jetbrains.kotlin.plugin.compose") version "2.4.21" apply false
}
