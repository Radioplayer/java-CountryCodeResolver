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

    // `testImplementation` extends `implementation`, so the coroutines artifact above is already on
    // the test classpath: the suspend functions are driven with plain `runBlocking`, which keeps
    // kotlinx-coroutines-test out of the dependency set (resolution is pure CPU work, no virtual time).
    testImplementation(libs.junit)
}

tasks.test {
    // Gradle no longer infers the test framework from the classpath: declare JUnit 4 explicitly.
    useJUnit()
    testLogging {
        events("passed", "skipped", "failed")
    }
}