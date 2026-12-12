import com.android.build.api.dsl.ApplicationExtension
import com.android.build.api.dsl.CommonExtension
import com.android.build.api.dsl.LibraryExtension

buildscript {
    dependencies {
        // Same toolchain as the team's other Android app: AGP 9.5 with the Kotlin 2.4 compiler.
        classpath(libs.kotlin.gradle.plugin)
    }
}

plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.android.library) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.kotlin.serialization) apply false
    alias(libs.plugins.ksp) apply false
    alias(libs.plugins.hilt) apply false
    alias(libs.plugins.ktlint) apply false
    alias(libs.plugins.detekt) apply false
}

/** Shared Android settings for every module, so module build files stay short. */
fun CommonExtension.smartAlarmDefaults() {
    compileSdk = 37
    defaultConfig.minSdk = 29
    defaultConfig.testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    compileOptions.sourceCompatibility = JavaVersion.VERSION_17
    compileOptions.targetCompatibility = JavaVersion.VERSION_17
    testOptions.unitTests.isIncludeAndroidResources = true
    testOptions.unitTests.all { it.maxHeapSize = "1g" }
    lint.warningsAsErrors = true
    lint.abortOnError = true
    lint.checkDependencies = false
    // Version bumps are a human decision tracked outside PR checks.
    lint.disable += setOf("GradleDependency", "NewerVersionAvailable", "AndroidGradlePluginVersion", "OldTargetApi")
    // androidx.lifecycle ships a lint jar built for an older lint API; lint skips it and reports this. Not our code.
    lint.disable += "ObsoleteLintCustomCheck"
}

subprojects {
    apply(plugin = "org.jlleitschuh.gradle.ktlint")
    apply(plugin = "dev.detekt")

    extensions.configure<dev.detekt.gradle.extensions.DetektExtension> {
        buildUponDefaultConfig.set(true)
        config.setFrom(rootProject.file("config/detekt/detekt.yml"))
        parallel.set(true)
    }

    pluginManager.withPlugin("com.android.application") {
        extensions.configure<ApplicationExtension> { smartAlarmDefaults() }
    }
    pluginManager.withPlugin("com.android.library") {
        extensions.configure<LibraryExtension> { smartAlarmDefaults() }
    }
}

/*
 * Rule 4 and D4: core and feature modules must not depend on provider SDK code. This is checked from the declared
 * dependency graph, so a violation fails CI instead of relying on review.
 */
val forbiddenProjectPrefixes = listOf(":provider:", ":wear", ":sync")
val forbiddenGroups = listOf(
    "androidx.health", // Health Services and Health Connect
    "com.google.android.gms:play-services-wearable", // Wearable Data Layer
    "com.samsung",
    "com.garmin",
)
val guardedPrefixes = listOf(":core:", ":feature:")

val boundaryViolations = provider {
    subprojects
        .filter { p -> guardedPrefixes.any { p.path.startsWith(it) } }
        .flatMap { p ->
            p.configurations
                .filter { !it.name.contains("test", ignoreCase = true) }
                .flatMap { c -> c.dependencies.map { d -> c to d } }
                .mapNotNull { (c, d) ->
                    val coordinate = if (d is ProjectDependency) d.path else "${d.group}:${d.name}"
                    val bad = forbiddenProjectPrefixes.any { coordinate.startsWith(it) } ||
                        forbiddenGroups.any { coordinate.startsWith(it) }
                    if (bad) "${p.path} (${c.name}) -> $coordinate" else null
                }
        }
        .distinct()
}

tasks.register("checkModuleBoundaries") {
    group = "verification"
    description = "Fails if a core or feature module depends on a provider SDK or provider module."
    val violations = boundaryViolations
    inputs.property("violations", violations)
    doLast {
        val found = violations.get()
        if (found.isNotEmpty()) {
            throw GradleException("Module boundary violations (rule 4):\n" + found.joinToString("\n"))
        }
        logger.lifecycle("Module boundaries OK")
    }
}
