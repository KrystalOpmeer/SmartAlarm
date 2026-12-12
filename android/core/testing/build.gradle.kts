plugins {
    alias(libs.plugins.android.library)
}

android {
    namespace = "com.smartalarm.core.testing"
}

dependencies {
    api(project(":core:alarm"))
    api(project(":core:data"))
    api(libs.junit)
    api(libs.kotlinx.coroutines.test)
    api(libs.robolectric)
    api(libs.androidx.test.core)
    api(libs.androidx.room.runtime)
    implementation(libs.hilt.android)
}
