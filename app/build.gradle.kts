plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.compose.multiplatform)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
    // Enable after placing google-services.json:
    // alias(libs.plugins.google.services)
    // alias(libs.plugins.firebase.crashlytics)
}

android {
    namespace = "zero.friends.pilllight"
    compileSdk = libs.versions.compileSdk.get().toInt()

    defaultConfig {
        applicationId = "zero.friends.pilllight"
        minSdk = libs.versions.minSdk.get().toInt()
        targetSdk = libs.versions.targetSdk.get().toInt()
        versionCode = libs.versions.versionCode.get().toInt()
        versionName = libs.versions.versionName.get()
        val admobAppId = "ca-app-pub-4169469417741632~8027991109"
        buildConfigField("String", "ADMOB_APP_ID", "\"$admobAppId\"")
        manifestPlaceholders["ADMOB_APP_ID"] = admobAppId
    }

    buildTypes {
        debug {
            isDebuggable = true
            // Google official Native Advanced test ad unit ID (safe for local device testing)
            buildConfigField("String", "HOME_NATIVE_AD_UNIT_ID", "\"ca-app-pub-3940256099942544/2247696110\"")
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            isDebuggable = false
            // Issued Native Advanced ad unit ("홈 하단 네이티브") in AdMob Console
            buildConfigField("String", "HOME_NATIVE_AD_UNIT_ID", "\"ca-app-pub-4169469417741632/3269276998\"")
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
            ndk {
                debugSymbolLevel = "SYMBOL_TABLE"
            }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
    }
}

dependencies {
    implementation(project(":shared"))
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.compose.multiplatform.runtime)
    implementation(libs.compose.multiplatform.foundation)
    implementation(libs.compose.multiplatform.ui)
    implementation(libs.compose.multiplatform.components.resources)
    implementation(libs.kotlin.inject.runtime)
    implementation(libs.timber)
    implementation(libs.ads.mobile.sdk)
    ksp(libs.kotlin.inject.compiler.ksp)
    testImplementation(libs.junit)
}
