// AGP 9 has Kotlin built in: no separate kotlin-android plugin and no kotlin { } block needed
// (the Kotlin jvmTarget follows compileOptions below).
plugins {
    id("com.android.application")
}

// Signing: CI passes these env vars. Locally (no env) the debug key is used.
val ksPath: String? = System.getenv("KEYSTORE_PATH")

android {
    namespace = "com.nejuni.lsd"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.nejuni.lsd"
        minSdk = 24
        targetSdk = 36
        versionCode = providers.gradleProperty("appVersionCode").orNull?.toInt() ?: 2
        versionName = providers.gradleProperty("appVersionName").orNull ?: "1.1"
    }

    sourceSets["main"].jniLibs.srcDirs("src/main/libs")
    buildFeatures { aidl = true }

    // Emit arm64, armeabi-v7a, and combined universal packages.
    splits {
        abi {
            isEnable = true
            reset()
            include("arm64-v8a", "armeabi-v7a")
            isUniversalApk = true
        }
    }

    signingConfigs {
        if (ksPath != null) {
            create("ci") {
                storeFile = file(ksPath)
                storePassword = System.getenv("KEYSTORE_PASSWORD")
                keyAlias = System.getenv("KEY_ALIAS")
                keyPassword = System.getenv("KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = if (ksPath != null) signingConfigs.getByName("ci") else signingConfigs.getByName("debug")
        }
    }

    packaging {
        jniLibs.useLegacyPackaging = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
        isCoreLibraryDesugaringEnabled = true
    }

    lint {
        abortOnError = false
        checkReleaseBuilds = false
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.17.0")
    implementation("androidx.recyclerview:recyclerview:1.4.0")
    implementation("org.apache.commons:commons-compress:1.28.0")
    implementation("dev.rikka.shizuku:api:13.1.5")
    implementation("dev.rikka.shizuku:provider:13.1.5")
    implementation("com.github.topjohnwu.libsu:service:5.2.2")
    coreLibraryDesugaring("com.android.tools:desugar_jdk_libs:2.1.5")
}
