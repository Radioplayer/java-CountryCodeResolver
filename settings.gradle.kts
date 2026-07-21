// This repo is designed to be mounted as a git submodule at <host>/radio-dns-resolver/. That is why
// the Gradle module lives at the ROOT of the repo (build.gradle.kts + src/ right here) rather than
// in a subfolder: once mounted at radio-dns-resolver/, it must stay a valid Gradle module for the
// host's `include(":radio-dns-resolver")`.
//
// Consequence: here the root project IS the library, and this settings.gradle.kts exists only to
// make the repo buildable on its own. When the repo is mounted as a submodule Gradle does NOT
// evaluate this file (the settings that count is the host's) — it stays inert.
pluginManagement {
    repositories {
        mavenCentral()
        gradlePluginPortal()
    }

    // build.gradle.kts applies `kotlin("jvm")` WITHOUT a version, and rightly so: that file is
    // shared with the host, where the version comes from the Kotlin Gradle Plugin that the host's
    // settings puts on the classpath. That host does not exist here (the root IS the module), so the
    // version must be given by hand.
    plugins {
        kotlin("jvm") version "2.2.20"
    }
}
plugins {
    id("org.gradle.toolchains.foojay-resolver-convention") version "1.0.0"
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        mavenCentral()
    }
}

rootProject.name = "radio-dns-resolver"
