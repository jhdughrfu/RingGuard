plugins {
    id("com.android.application")
}

android {
    namespace = "com.ringguard.app"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.ringguard.app"
        minSdk = 26
        targetSdk = 36
        versionCode = 1
        versionName = "1.0"
    }

    // CI passes these in, see .github/workflows/release.yml
    val ks = System.getenv("RG_KEYSTORE")?.takeIf { file(it).exists() }
    signingConfigs {
        if (ks != null) create("release") {
            storeFile = file(ks)
            storePassword = System.getenv("RG_KEYSTORE_PASSWORD")
            keyAlias = System.getenv("RG_KEY_ALIAS")
            keyPassword = System.getenv("RG_KEY_PASSWORD")
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            if (ks != null) signingConfig = signingConfigs.getByName("release")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
