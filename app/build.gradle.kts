plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}
android {
    namespace = "com.adrianrb.webgptcustom"
    compileSdk = 36
    defaultConfig {
        applicationId = "com.adrianrb.webgptcustom"
        minSdk = 21
        targetSdk = 36
        versionCode = 4
        versionName = "0.0.1.3"
    }
    val keystore = file("release.keystore")
    signingConfigs {
        create("release") {
            if (keystore.exists()) {
                storeFile = keystore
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
            signingConfig = if (keystore.exists()) signingConfigs.getByName("release") else null
            isDebuggable = false
            isJniDebuggable = false
        }
        debug {
            applicationIdSuffix = ".dev"
            versionNameSuffix = "-dev"
            isDebuggable = true
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures {
        buildConfig = false
        viewBinding = false
        dataBinding = false
    }
    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
            excludes += "/META-INF/*.kotlin_module"
        }
    }
}
dependencies {
    // Host tests only: no added runtime libraries.
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
}
