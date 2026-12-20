plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

// Firebase config. The google-services plugin needs app/google-services.json; without it the app still builds and
// shows a "Firebase is not configured" screen instead of crashing.
if (file("google-services.json").exists()) {
    apply(plugin = "com.google.gms.google-services")
}

// ---- Release signing -------------------------------------------------------------------------------------
// Credentials come only from environment variables (GitHub Actions Secrets). Nothing is hardcoded or committed.
//   KEYSTORE_FILE      path to the decoded .jks (the workflow decodes KEYSTORE_BASE64 into the runner temp dir)
//   KEYSTORE_PASSWORD  keystore password
//   KEY_ALIAS          key alias
//   KEY_PASSWORD       key password
fun signingEnv(name: String): String? = providers.environmentVariable(name).orNull?.trim()?.takeIf { it.isNotEmpty() } // trim: pasted secrets often carry a trailing newline

val releaseKeystoreFile = signingEnv("KEYSTORE_FILE")?.let(::file)
val releaseKeystorePassword = signingEnv("KEYSTORE_PASSWORD")
val releaseKeyAlias = signingEnv("KEY_ALIAS")
val releaseKeyPassword = signingEnv("KEY_PASSWORD")

val hasReleaseSigning = releaseKeystoreFile?.isFile == true &&
    releaseKeystorePassword != null && releaseKeyAlias != null && releaseKeyPassword != null

// Debug builds and IDE sync never need credentials. Only fail when a release artifact is actually requested.
val releaseRequested = gradle.startParameter.taskNames.any { it.contains("release", ignoreCase = true) }
if (releaseRequested && !hasReleaseSigning) {
    val missing = buildList {
        if (releaseKeystoreFile?.isFile != true) add("KEYSTORE_FILE (path to an existing .jks)")
        if (releaseKeystorePassword == null) add("KEYSTORE_PASSWORD")
        if (releaseKeyAlias == null) add("KEY_ALIAS")
        if (releaseKeyPassword == null) add("KEY_PASSWORD")
    }
    throw GradleException(
        "Release signing is not configured. Missing: ${missing.joinToString()}. " +
            "Refusing to build an unsigned or debug-signed release. See README > Release Signing."
    )
}

// Second line of defense: even if a release task is reached indirectly (IDE, task abbreviation, dependsOn),
// refuse to package or bundle a release without signing credentials instead of producing a debug-signed/unsigned file.
val signingConfigured = hasReleaseSigning
tasks.matching { it.name in setOf("packageRelease", "bundleRelease", "signReleaseBundle") }.configureEach {
    doFirst {
        check(signingConfigured) { "Release signing credentials are missing; refusing to build a release." }
    }
}

android {
    namespace = "app.notes.secret.cwp"
    compileSdk {
        // androidx.core 1.19 / lifecycle 2.11 require compileSdk 37+. targetSdk is unchanged; minSdk is 26 (Android 8.0+).
        version = release(version = 37)
    }

    defaultConfig {
        applicationId = "app.notes.secret.cwp"
        minSdk = 26
        //noinspection OldTargetApi
        targetSdk = 36
        versionCode = 1
        versionName = "1.0"

        // Real phones are arm64 or 32-bit ARM. Leaving out the x86 emulator libraries makes the APK much smaller
        // (the WebRTC library used for calls is the biggest part).
        ndk {
            abiFilters += listOf("arm64-v8a", "armeabi-v7a")
        }

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    signingConfigs {
        if (hasReleaseSigning) {
            create("release") {
                storeFile = releaseKeystoreFile
                storePassword = releaseKeystorePassword
                keyAlias = releaseKeyAlias
                keyPassword = releaseKeyPassword
                // All four APK signature schemes, signed with the same release key. V1 is not on by default for minSdk 24+,
                // so it is enabled explicitly. V4 also writes the app-release.apk.idsig file next to the APK.
                enableV1Signing = true
                enableV2Signing = true
                enableV3Signing = true
                enableV4Signing = true
            }
        }
    }

    buildTypes {
        release {
            optimization {
                enable = false
            }
            signingConfig = signingConfigs.findByName("release")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }
    buildFeatures {
        compose = true
    }
    packaging {
        jniLibs {
            // Compress native libraries inside the APK: a smaller file to download, at the cost of a bit more storage once installed.
            useLegacyPackaging = true
        }
    }
}

dependencies {
//    Compose and relative libraries version management
    implementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(platform(libs.androidx.compose.bom))

//    AndroidX core and lifecycle
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)

//    Compose Preview tool
    implementation(libs.androidx.compose.ui.tooling.preview)
    debugImplementation(libs.androidx.compose.ui.tooling)

//    Compose foundation
    implementation(libs.androidx.compose.foundation)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.extended)
    implementation(libs.kyant.backdrop)
    implementation(libs.androidx.biometric)
    implementation(platform(libs.firebase.bom))
    implementation(libs.firebase.auth)
    implementation(libs.firebase.firestore)
    implementation(libs.firebase.config)
    implementation(libs.firebase.storage)
    implementation(libs.livekit.android)
    implementation(libs.androidx.fragment)

//    Compose navigation
    implementation(libs.androidx.navigation.compose)

//    JSON serialization library, works with the Kotlin serialization plugin
    implementation(libs.kotlinx.serialization.json)

//    Google Drive integration (REST v3 over OkHttp, authorization via Google Identity Services)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.coroutines.play.services)
    implementation(libs.play.services.auth)
    implementation(libs.okhttp)
    implementation(libs.androidx.work.runtime.ktx)

//    Local unit test
    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.okhttp.mockwebserver)

//    Instrumented UI test
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(libs.androidx.junit)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
}