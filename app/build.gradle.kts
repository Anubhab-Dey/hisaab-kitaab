plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
    alias(libs.plugins.room3)
}

// Release signing comes from environment variables, set by GitHub Actions from
// repository secrets. The same key must sign every release, or Android refuses
// to install the update over the old app.
val releaseKeystore: String? = System.getenv("HK_KEYSTORE_PATH")

android {
    namespace = "com.hisaabkitaab"
    compileSdk {
        version = release(37) {
            minorApiLevel = 2
        }
    }

    defaultConfig {
        applicationId = "com.hisaabkitaab"
        minSdk = 29 // Android 10 (decision 0010)
        targetSdk = 36
        // CI passes the run number so every build installs over the previous one.
        versionCode = (System.getenv("HK_VERSION_CODE") ?: "1").toInt()
        versionName = System.getenv("HK_VERSION_NAME") ?: "0.1.0-dev"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    signingConfigs {
        if (releaseKeystore != null) {
            create("release") {
                storeFile = file(releaseKeystore)
                storePassword = System.getenv("HK_KEYSTORE_PASSWORD")
                keyAlias = System.getenv("HK_KEY_ALIAS")
                keyPassword = System.getenv("HK_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.findByName("release")
        }
        debug {
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    lint {
        // Lint runs on GitHub for every push; any error fails the build.
        abortOnError = true
        checkDependencies = true
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
        animationsDisabled = true
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }
}

room3 {
    // Schema history is committed so database migrations can be checked.
    schemaDirectory("$projectDir/schemas")
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    // Fingerprint unlock for the app lock (BiometricPrompt).
    implementation(libs.androidx.biometric)

    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.ui.tooling.preview)
    implementation(libs.compose.material3)
    debugImplementation(libs.compose.ui.tooling)

    // One coroutines version for the app and its tests (a mismatch crashes device tests).
    implementation(platform(libs.kotlinx.coroutines.bom))
    implementation(libs.kotlinx.coroutines.android)
    testImplementation(platform(libs.kotlinx.coroutines.bom))
    androidTestImplementation(platform(libs.kotlinx.coroutines.bom))

    // Room's test helper reads schema files with kotlinx-serialization 1.8; an older copy pulled in
    // by the app would win in the test APK and crash it (AbstractMethodError). Pin one version.
    implementation(platform(libs.kotlinx.serialization.bom))
    androidTestImplementation(platform(libs.kotlinx.serialization.bom))
    // JSON for edit-history snapshots and merge logs (tree API only, no compiler plugin).
    implementation(libs.kotlinx.serialization.json)

    implementation(libs.room3.runtime)
    implementation(libs.sqlite.bundled)
    ksp(libs.room3.compiler)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)

    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.kotlinx.coroutines.test)
    androidTestImplementation(libs.room3.testing)
    androidTestImplementation(platform(libs.compose.bom))
    androidTestImplementation(libs.compose.ui.test.junit4)
    androidTestImplementation(libs.compose.ui.test.junit4.accessibility)
    debugImplementation(libs.compose.ui.test.manifest)
}
