plugins {
    id("com.android.application")
}

android {
    namespace = "com.fyt.autostart"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.fyt.autostart"
        minSdk = 26
        targetSdk = 29
        versionCode = 5
        versionName = "1.2.2"
    }

    buildFeatures {
        buildConfig = true
    }

    signingConfigs {
        create("release") {
            storeFile = file("../keystore/fyt_autostart.jks")
            storePassword = "fytautostart2026"
            keyAlias = "fyt_autostart"
            keyPassword = "fytautostart2026"
        }
    }

    buildTypes {
        debug {
            signingConfig = signingConfigs.getByName("release")
        }
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("release")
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
}

dependencies {
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("androidx.recyclerview:recyclerview:1.3.2")
    implementation("com.google.android.material:material:1.12.0")
    implementation("androidx.constraintlayout:constraintlayout:2.2.0")
    implementation("androidx.viewpager2:viewpager2:1.1.0")
}
