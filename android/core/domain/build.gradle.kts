plugins {
    id("org.jetbrains.kotlin.jvm")
    alias(libs.plugins.kotlin.serialization)
}

// Pure Kotlin: no Android, no provider SDKs (D4 module 3).
java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

kotlin {
    compilerOptions.jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
}

dependencies {
    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.serialization.json)
}

tasks.test {
    // Golden cases live outside the Android tree so iOS reads the same files (shared-spec/).
    systemProperty("sharedSpecDir", rootProject.file("../shared-spec").absolutePath)
    inputs.dir(rootProject.file("../shared-spec"))
}
