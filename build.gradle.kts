plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ktlint)
    alias(libs.plugins.roborazzi)
}

android {
    namespace = "dev.chemi.flock"
    compileSdk = 35

    defaultConfig {
        applicationId = "dev.chemi.flock"
        minSdk = 31
        targetSdk = 35
        versionCode = 1
        versionName = "1.0.0"
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            // Sideloaded personal app: release reuses the debug key, like :app. Not for distribution.
            signingConfig = signingConfigs.getByName("debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }

    buildFeatures {
        compose = true
        // BuildConfig.DEBUG gates the mascot's debug-only renderer switch (mascot/bakeoff).
        buildConfig = true
    }

    testOptions {
        // Robolectric renders the mascot's screenshot tests from the merged resources.
        unitTests.isIncludeAndroidResources = true
        // -Dmascot.updateGolden=true rewrites the mascot replay's golden timeline (see ReplayTest).
        unitTests.all { it.systemProperty("mascot.updateGolden", System.getProperty("mascot.updateGolden") ?: "false") }
    }
}

kotlin {
    jvmToolchain(21)
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.foundation)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.core)
    implementation(libs.play.services.code.scanner)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.okhttp)

    testImplementation(libs.junit)
    testImplementation(libs.okhttp.mockwebserver)
    testImplementation(libs.kotlinx.coroutines.test)
    // Renderer bakeoff prototype (mascot/bakeoff/LottieMascot.kt).
    implementation(libs.lottie.compose)
    // Renderer bakeoff prototype (mascot/bakeoff/RiveMascot.kt).
    implementation(libs.rive.android)
    constraints {
        // rive-android asks for androidx.core 1.17, which needs compileSdk 36; .toolchain has 35.
        implementation("androidx.core:core") { version { strictly("1.16.0") } }
        implementation("androidx.core:core-ktx") { version { strictly("1.16.0") } }
    }

    testImplementation(platform(libs.androidx.compose.bom))
    testImplementation(libs.androidx.compose.ui.test.junit4)
    testImplementation(libs.robolectric)
    testImplementation(libs.roborazzi)
    testImplementation(libs.roborazzi.compose)
    testImplementation(libs.roborazzi.junit.rule)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
}

// Screenshot goldens live in the repo and are verified on every unit test run. Re-record them with
// ./gradlew recordRoborazziDebug (see AGENTS.md).
roborazzi {
    outputDir.set(file("src/test/screenshots"))
}

ktlint {
    version.set(libs.versions.ktlint)
    android.set(true)
}
