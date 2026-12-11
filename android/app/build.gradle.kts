plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// Version and repo come from the release tag in CI: -PappVersion=1.2.3 -PghRepo=owner/name
val appVersion = (project.findProperty("appVersion") as String?) ?: "1.0.0"
val ghRepo = (project.findProperty("ghRepo") as String?) ?: "xskhirtladze/JIGRATV"
val versionParts = appVersion.split("-")[0].split(".").map { it.toIntOrNull() ?: 0 } + listOf(0, 0, 0)
val computedVersionCode = versionParts[0] * 10000 + versionParts[1] * 100 + versionParts[2]

android {
    namespace = "com.homecinema.app"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.homecinema.app"
        minSdk = 21
        targetSdk = 35
        versionCode = maxOf(1, computedVersionCode)
        versionName = appVersion
        buildConfigField("String", "GH_REPO", "\"$ghRepo\"")
    }

    signingConfigs {
        create("release") {
            val ks = System.getenv("ANDROID_KEYSTORE_FILE")
            if (ks != null && file(ks).exists()) {
                storeFile = file(ks)
                storePassword = System.getenv("ANDROID_KEYSTORE_PASSWORD")
                keyAlias = System.getenv("ANDROID_KEY_ALIAS")
                keyPassword = System.getenv("ANDROID_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            val rel = signingConfigs.getByName("release")
            signingConfig = if (rel.storeFile != null) rel else signingConfigs.getByName("debug")
        }
    }

    // The shared web UI lives in ../../app (repo root). Blocklist goes in src/main/assets.
    sourceSets["main"].assets.srcDirs("src/main/assets", "../../app")

    buildFeatures { buildConfig = true }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }

    // Keep the APK file name stable for the release page.
    applicationVariants.all {
        outputs.all {
            (this as com.android.build.gradle.internal.api.BaseVariantOutputImpl).outputFileName =
                "HomeCinema-$appVersion.apk"
        }
    }
}

dependencies {
    // Pinned to versions that still support minSdk 21 (old projectors).
    implementation("androidx.webkit:webkit:1.12.1")
    implementation("androidx.core:core:1.13.1")
}
