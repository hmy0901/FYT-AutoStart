import java.util.Properties

plugins {
    id("com.android.application")
}

// Load signing configuration from untracked local file (signing.properties) or environment variables.
// Never hardcode keystore passwords in tracked Gradle files.
val signingPropsFile = rootProject.file("signing.properties")
val signingProps = Properties()
if (signingPropsFile.isFile) {
    signingPropsFile.inputStream().use { signingProps.load(it) }
}

fun resolveSigningValue(propKey: String, envKey: String): String {
    val fromFile = signingProps.getProperty(propKey)?.trim()
    if (!fromFile.isNullOrEmpty()) return fromFile
    return System.getenv(envKey)?.trim().orEmpty()
}

val releaseKeystorePath = resolveSigningValue("storeFile", "FYT_KEYSTORE_PATH")
    .ifEmpty { "keystore/fyt_autostart.jks" }
val releaseStoreFile = rootProject.file(releaseKeystorePath)
val releaseStorePassword = resolveSigningValue("storePassword", "FYT_KEYSTORE_PASSWORD")
val releaseKeyAlias = resolveSigningValue("keyAlias", "FYT_KEY_ALIAS")
val releaseKeyPassword = resolveSigningValue("keyPassword", "FYT_KEY_PASSWORD")

val hasCompleteReleaseSigning = releaseStoreFile.isFile
    && releaseStorePassword.isNotEmpty()
    && releaseKeyAlias.isNotEmpty()
    && releaseKeyPassword.isNotEmpty()

android {
    namespace = "com.fyt.autostart"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.fyt.autostart"
        minSdk = 26
        targetSdk = 29
        // Phase 3 diagnostic candidate (upgradable in-place from beta.2 v8, diag.1 v9 & diag.2 v10;
        // formal v1.3.0-beta.3 will use versionCode >= 12 once real-vehicle acceptance passes).
        versionCode = 11
        versionName = "1.3.0-beta.2.diag.3"
    }

    buildFeatures {
        buildConfig = true
    }

    signingConfigs {
        if (hasCompleteReleaseSigning) {
            create("release") {
                storeFile = releaseStoreFile
                storePassword = releaseStorePassword
                keyAlias = releaseKeyAlias
                keyPassword = releaseKeyPassword
            }
        }
    }

    buildTypes {
        debug {
            // Side-by-side debug variant so testers do not need to uninstall production com.fyt.autostart.
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
        }
        release {
            isMinifyEnabled = false
            signingConfig = if (hasCompleteReleaseSigning) {
                signingConfigs.getByName("release")
            } else {
                null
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

    testOptions {
        unitTests {
            isReturnDefaultValues = true
        }
    }

    lint {
        // Sideloaded FYT UIS7862 Android 10 head-unit app intentionally targets API 29.
        disable += "ExpiredTargetSdkVersion"
    }
}

tasks.register("verifyReleaseSigningConfig") {
    group = "verification"
    description = "Fails explicitly when the original release keystore or signing credentials are missing."
    doLast {
        val missing = mutableListOf<String>()
        if (!releaseStoreFile.isFile) {
            missing.add("Keystore file not found at: ${releaseStoreFile.absolutePath}")
        }
        if (releaseStorePassword.isEmpty()) {
            missing.add("storePassword (or env FYT_KEYSTORE_PASSWORD)")
        }
        if (releaseKeyAlias.isEmpty()) {
            missing.add("keyAlias (or env FYT_KEY_ALIAS)")
        }
        if (releaseKeyPassword.isEmpty()) {
            missing.add("keyPassword (or env FYT_KEY_PASSWORD)")
        }
        if (missing.isNotEmpty()) {
            throw GradleException(
                "Formal signed release build aborted: missing release signing configuration.\n" +
                    "Missing items:\n - " + missing.joinToString("\n - ") + "\n" +
                    "Provide the original keystore and configure untracked signing.properties " +
                    "(see signing.properties.example) or FYT_KEYSTORE_* environment variables.\n" +
                    "For unsigned builds without the keystore, run ':app:assembleRelease' instead."
            )
        }
    }
}

tasks.register("assembleSignedRelease") {
    group = "build"
    description = "Verifies release signing configuration and builds a formally signed Release APK."
    dependsOn("verifyReleaseSigningConfig", "assembleRelease")
}

dependencies {
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("androidx.recyclerview:recyclerview:1.3.2")
    implementation("com.google.android.material:material:1.12.0")
    implementation("androidx.constraintlayout:constraintlayout:2.2.0")
    implementation("androidx.viewpager2:viewpager2:1.1.0")

    // Optional Shizuku API (official Maven Central artifacts, only active when user installs & grants Shizuku)
    implementation("dev.rikka.shizuku:api:13.1.5")
    implementation("dev.rikka.shizuku:provider:13.1.5")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
}
