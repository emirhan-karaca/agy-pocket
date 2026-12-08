plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
}

val releaseKeystoreFile = System.getenv("ANDROID_KEYSTORE_FILE")
val releaseKeystorePassword = System.getenv("ANDROID_KEYSTORE_PASSWORD")
val releaseKeyAlias = System.getenv("ANDROID_KEY_ALIAS")
val releaseKeyPassword = System.getenv("ANDROID_KEY_PASSWORD")

val hasReleaseSigningConfig =
    !releaseKeystoreFile.isNullOrBlank() &&
        !releaseKeystorePassword.isNullOrBlank() &&
        !releaseKeyAlias.isNullOrBlank() &&
        !releaseKeyPassword.isNullOrBlank()

android {
    namespace = "dev.agypocket.app"
    compileSdk = 35

    defaultConfig {
        applicationId = "dev.agypocket.app"
        minSdk = 29
        targetSdk = 35
        versionCode = 1
        versionName = "0.1.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        vectorDrawables {
            useSupportLibrary = true
        }
    }

    signingConfigs {
        create("release") {
            if (hasReleaseSigningConfig) {
                storeFile = file(releaseKeystoreFile!!)
                storePassword = releaseKeystorePassword
                keyAlias = releaseKeyAlias
                keyPassword = releaseKeyPassword
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            if (hasReleaseSigningConfig) {
                signingConfig = signingConfigs.getByName("release")
            }
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    androidResources {
        noCompress += listOf("tgz")
    }

    packaging {
        jniLibs {
            // Keep libagy.so extracted in nativeLibraryDir so ProcessBuilder can exec it on Android 10-16
            useLegacyPackaging = true
            keepDebugSymbols += "**/libagy.so"
        }
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

// Automatically bundle LF-normalized AVF installer + Android SDK installer + bridge source tarball into APK assets
// so users never need `git clone` inside Android Linux Terminal or Termux.
val avfTarballDir = layout.buildDirectory.dir("generated/avfTarball")
val bridgeDir = rootProject.projectDir.resolve("../bridge")

val packageBridgeSourceTarball by tasks.registering(Tar::class) {
    from(bridgeDir) {
        include("Cargo.toml", "Cargo.lock", "src/**")
        // Ensure Unix LF line endings inside tarball
        filePermissions { unix("0644") }
    }
    archiveFileName.set("agy-bridge-src.tgz")
    destinationDirectory.set(avfTarballDir)
    compression = Compression.GZIP
}

abstract class PrepareAvfSetupAssetsTask : DefaultTask() {
    @get:InputFile
    abstract val tarballFile: RegularFileProperty

    @get:InputFile
    abstract val setupScript: RegularFileProperty

    @get:Optional
    @get:InputFile
    abstract val sdkScript: RegularFileProperty

    @get:Optional
    @get:InputFile
    abstract val prebuiltBinary: RegularFileProperty

    @get:OutputDirectory
    abstract val outputDir: DirectoryProperty

    @TaskAction
    fun generate() {
        val targetDir = outputDir.get().asFile
        targetDir.mkdirs()
        tarballFile.get().asFile.copyTo(targetDir.resolve("agy-bridge-src.tgz"), overwrite = true)

        // Normalize CRLF -> LF strictly so Debian/Termux bash never hits \r errors
        val lfScript = setupScript.get().asFile.readText(Charsets.UTF_8).replace("\r\n", "\n")
        targetDir.resolve("agy-setup.sh").writeText(lfScript, Charsets.UTF_8)

        sdkScript.orNull?.asFile?.takeIf { it.exists() }?.let { src ->
            val lfSdk = src.readText(Charsets.UTF_8).replace("\r\n", "\n")
            targetDir.resolve("agy-android-sdk.sh").writeText(lfSdk, Charsets.UTF_8)
        }

        prebuiltBinary.orNull?.asFile?.takeIf { it.exists() }?.let { bin ->
            bin.copyTo(targetDir.resolve("agy-bridge-arm64"), overwrite = true)
        }
    }
}

androidComponents {
    onVariants { variant ->
        val capName = variant.name.replaceFirstChar { it.uppercase() }
        val taskProvider = tasks.register<PrepareAvfSetupAssetsTask>("prepareAvfSetupAssets$capName") {
            dependsOn(packageBridgeSourceTarball)
            tarballFile.set(packageBridgeSourceTarball.flatMap { it.archiveFile })
            setupScript.set(bridgeDir.resolve("scripts/install-avf.sh"))
            val sdkFile = bridgeDir.resolve("scripts/install-android-sdk.sh")
            if (sdkFile.exists()) {
                sdkScript.set(sdkFile)
            }
            val prebuiltFile = bridgeDir.resolve("prebuilt/agy-bridge-arm64")
            if (prebuiltFile.exists()) {
                prebuiltBinary.set(prebuiltFile)
            }
        }
        variant.sources.assets?.addGeneratedSourceDirectory(
            taskProvider,
            PrepareAvfSetupAssetsTask::outputDir
        )
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.12.01")
    implementation(composeBom)
    androidTestImplementation(composeBom)

    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("androidx.activity:activity-compose:1.9.3")

    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")

    // Networking & JSON-RPC / ACP serialization
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.7.3")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.11.0")

    // CameraX + pure-JVM ZXing for offline QR code pairing (zero Play Services requirement)
    val cameraXVersion = "1.4.1"
    implementation("androidx.camera:camera-core:$cameraXVersion")
    implementation("androidx.camera:camera-camera2:$cameraXVersion")
    implementation("androidx.camera:camera-lifecycle:$cameraXVersion")
    implementation("androidx.camera:camera-view:$cameraXVersion")
    implementation("com.google.zxing:core:3.5.3")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.9.0")
    debugImplementation("androidx.compose.ui:ui-tooling")
}
