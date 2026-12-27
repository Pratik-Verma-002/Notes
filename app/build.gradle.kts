import javax.inject.Inject
import org.gradle.process.ExecOperations

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

// ---- Rust native engine (../native) ------------------------------------------------------------------------
// Every build compiles the engine with cargo-ndk and regenerates its Kotlin bindings, so the two can't drift.
// Needs: Rust (rustup), `cargo install cargo-ndk`, and the Android NDK. See README_NATIVE.md.
val nativeAbis = listOf("arm64-v8a", "armeabi-v7a", "x86_64", "x86")
val nativeCrate = rootProject.layout.projectDirectory.dir("native")
val rustSources = fileTree(nativeCrate) { exclude("target/**") }

abstract class CargoNdkTask : DefaultTask() {
    @get:InputFiles @get:PathSensitive(PathSensitivity.RELATIVE) abstract val sources: ConfigurableFileCollection
    @get:Input abstract val abis: ListProperty<String>
    @get:Internal abstract val crateDir: DirectoryProperty
    @get:Internal abstract val ndkDir: DirectoryProperty
    @get:OutputDirectory abstract val outputDir: DirectoryProperty
    @get:Inject abstract val execOps: ExecOperations

    @TaskAction
    fun build() {
        val out = outputDir.get().asFile
        out.deleteRecursively()
        out.mkdirs()
        val targets = abis.get().flatMap { listOf("-t", it) }
        execOps.exec {
            workingDir = crateDir.get().asFile
            environment("ANDROID_NDK_HOME", ndkDir.get().asFile.absolutePath)
            commandLine(listOf("cargo", "ndk") + targets + listOf("--platform", "26", "-o", out.absolutePath, "build", "--release", "--locked"))
        }
    }
}

abstract class UniffiBindgenTask : DefaultTask() {
    @get:InputDirectory @get:PathSensitive(PathSensitivity.RELATIVE) abstract val libraries: DirectoryProperty
    @get:Internal abstract val crateDir: DirectoryProperty
    @get:OutputDirectory abstract val outputDir: DirectoryProperty
    @get:Inject abstract val execOps: ExecOperations

    @TaskAction
    fun generate() {
        val out = outputDir.get().asFile
        out.deleteRecursively()
        out.mkdirs()
        val library = libraries.get().asFile.resolve("arm64-v8a/libnotes_engine.so")
        execOps.exec {
            workingDir = crateDir.get().asFile
            commandLine(
                "cargo", "run", "--locked", "--features", "bindgen", "--bin", "uniffi-bindgen", "--",
                "generate", "--library", library.absolutePath, "--language", "kotlin", "--no-format", "--out-dir", out.absolutePath,
            )
        }
    }
}

androidComponents {
    onVariants { variant ->
        val suffix = variant.name.replaceFirstChar { it.uppercase() }
        val cargo = tasks.register<CargoNdkTask>("cargoNdk$suffix") {
            sources.from(rustSources)
            abis.set(nativeAbis)
            crateDir.set(nativeCrate)
            ndkDir.set(androidComponents.sdkComponents.ndkDirectory)
        }
        variant.sources.jniLibs?.addGeneratedSourceDirectory(cargo, CargoNdkTask::outputDir)
        val bindgen = tasks.register<UniffiBindgenTask>("uniffiBindings$suffix") {
            libraries.set(cargo.flatMap { it.outputDir })
            crateDir.set(nativeCrate)
        }
        variant.sources.java?.addGeneratedSourceDirectory(bindgen, UniffiBindgenTask::outputDir)
    }
}

// JVM unit tests call the real engine through a desktop build of the same library.
val cargoHostBuild = tasks.register<Exec>("cargoHostBuild") {
    workingDir = nativeCrate.asFile
    commandLine("cargo", "build", "--release", "--locked")
}
tasks.withType<Test>().configureEach {
    dependsOn(cargoHostBuild)
    systemProperty("jna.library.path", nativeCrate.dir("target/release").asFile.absolutePath)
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
        // Each GitHub build gets a higher version, so the in-app updater can tell releases apart.
        val build = System.getenv("GITHUB_RUN_NUMBER")?.toIntOrNull() ?: 0
        versionCode = 1 + build
        versionName = "1.0.$build"

        // arm64 and 32-bit ARM phones, plus x86_64 and x86 (emulators, Chromebooks). Releases also ship one APK per ABI.
        ndk {
            abiFilters += nativeAbis
        }

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    ndkVersion = "28.2.13676358"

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
    // UniFFI bindings load the Rust library through JNA (AAR on Android, JAR for JVM unit tests).
    implementation("net.java.dev.jna:jna:${libs.versions.jna.get()}@aar")
    testImplementation(libs.jna)

//    Compose and relative libraries version management
    implementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(platform(libs.androidx.compose.bom))

//    AndroidX core and lifecycle
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation("androidx.lifecycle:lifecycle-runtime-compose:${libs.versions.lifecycleVersion.get()}")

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