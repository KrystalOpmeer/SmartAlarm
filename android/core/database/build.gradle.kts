plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt)
}

android {
    namespace = "com.smartalarm.core.database"
}

dependencies {
    implementation(libs.androidx.room.runtime)
    api(libs.androidx.sqlite)
    implementation(libs.sqlcipher.android)
    implementation(libs.hilt.android)
    implementation(libs.kotlinx.coroutines.android)
    ksp(libs.androidx.room.compiler)
    ksp(libs.hilt.compiler)

    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.test.core)
    testImplementation(libs.androidx.test.ext.junit)
    testImplementation(libs.androidx.room.testing)
    testImplementation(libs.androidx.sqlite.framework)
    testImplementation(libs.kotlinx.coroutines.test)
}

ksp {
    // Exported schemas are checked in (D6) and feed the migration tests.
    arg("room.schemaLocation", "$projectDir/schemas")
    arg("room.generateKotlin", "true")
}

android {
    // MigrationTestHelper reads exported schemas from assets. Robolectric only sees merged variant assets, so the
    // schemas are added to debug builds (never release).
    sourceSets.getByName("debug").assets.directories.add("$projectDir/schemas")
}
