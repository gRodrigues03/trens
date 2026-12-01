plugins {
    alias(libs.plugins.android.application)
}

android {
    namespace = "com.rdrgs.trens"
    compileSdk = 37

    defaultConfig {
        applicationId = "com.rdrgs.trens"
        minSdk = 26
        targetSdk = 37
        versionCode = 8
        versionName = "8"
        vectorDrawables {
            useSupportLibrary = false
        }
    }

    buildFeatures {
        buildConfig = false
        resValues = false
        shaders = false
    }

    signingConfigs {
        getByName("debug") {
            enableV1Signing = false
            enableV2Signing = true
        }
        create("release") {
            enableV1Signing = false
            enableV2Signing = true
            storeFile = signingConfigs.getByName("debug").storeFile
            storePassword = signingConfigs.getByName("debug").storePassword
            keyAlias = signingConfigs.getByName("debug").keyAlias
            keyPassword = signingConfigs.getByName("debug").keyPassword
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            isCrunchPngs = false
            signingConfig = signingConfigs.getByName("release")
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }
    androidResources {
        localeFilters += listOf("pt-rBR")
    }
    packaging {
        resources {
            excludes += setOf(
                "META-INF/**",
                "kotlin/**",
                "**/*.kotlin_builtins",
                "**/*.kotlin_metadata"
            )
        }
    }
}

kotlin {
    compilerOptions {
        freeCompilerArgs.addAll(
            "-Xno-call-assertions",
            "-Xno-param-assertions",
            "-Xno-receiver-assertions",
            "-Xno-source-debug-extension",
        )
    }
}

dependencies {}


