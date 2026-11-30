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
        versionCode = 6
        versionName = "6"
        vectorDrawables {
            useSupportLibrary = false
        }
    }

    buildFeatures {
        buildConfig = false
        resValues = false
        shaders = false
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            isCrunchPngs = false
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
        )
    }
}

dependencies {}


