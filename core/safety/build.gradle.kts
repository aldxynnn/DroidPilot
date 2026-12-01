plugins {
    alias(libs.plugins.android.library)
}

android {
    namespace = "com.aldxynnnn.droidpilot.core.safety"
    compileSdk {
        version = release(37)
    }

    defaultConfig {
        minSdk = 29
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
}

dependencies {
    implementation(project(":core:model"))
    testImplementation(libs.junit)
}
