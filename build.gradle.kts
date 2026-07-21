plugins {
    id("java-library")
    // Version is provided by the host settings when mounted as a submodule, or by this repo's own
    // settings.gradle.kts when built standalone.
    kotlin("jvm")
}

// Modern configuration via source/target compatibility.
java {
    sourceCompatibility = JavaVersion.VERSION_21
    targetCompatibility = JavaVersion.VERSION_21
}

dependencies {
    // The Kotlin standard library is added automatically; coroutines are the only external dependency.
    implementation(libs.kotlinx.coroutines.core)
}