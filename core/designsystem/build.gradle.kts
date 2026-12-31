import com.android.build.gradle.LibraryExtension
import org.jetbrains.kotlin.gradle.dsl.KotlinVersion

plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.compose.multiplatform)
    kotlin("plugin.compose")
}

val isIosOnly = providers.gradleProperty("iosOnly").map(String::toBoolean).getOrElse(false)

if (!isIosOnly) {
    apply(plugin = libs.plugins.android.library.get().pluginId)
    extensions.configure<LibraryExtension>("android") {
        namespace = "zero.pilllight.core.designsystem"
        compileSdk = libs.versions.compileSdk.get().toInt()
        defaultConfig { minSdk = libs.versions.minSdk.get().toInt() }
        compileOptions {
            sourceCompatibility = JavaVersion.VERSION_21
            targetCompatibility = JavaVersion.VERSION_21
        }
        testOptions {
            unitTests.isReturnDefaultValues = true
        }
    }
}

compose.resources {
    publicResClass = true
    packageOfResClass = "zero.pilllight.core.designsystem.resources"
}

kotlin {
    compilerOptions {
        languageVersion.set(KotlinVersion.KOTLIN_2_4)
        apiVersion.set(KotlinVersion.KOTLIN_2_4)
    }
    jvmToolchain(21)
    if (!isIosOnly) androidTarget()
    iosArm64()
    iosSimulatorArm64()

    sourceSets {
        commonMain.dependencies {
            implementation(project(":core:model"))
            implementation(libs.compose.multiplatform.runtime)
            implementation(libs.compose.multiplatform.foundation)
            implementation(libs.compose.multiplatform.material)
            implementation(libs.compose.multiplatform.ui)
            implementation(libs.compose.multiplatform.components.resources)
            api(libs.compottie)
            api(libs.coil.compose)
            implementation(libs.coil.network.ktor3)
            implementation(libs.ktor.client.core)
        }
        commonTest.dependencies {
            implementation(kotlin("test"))
        }
        if (!isIosOnly) {
            getByName("androidMain").dependencies {
                implementation(libs.ktor.client.okhttp)
            }
            getByName("androidUnitTest").dependencies {
                implementation(libs.kotlin.coroutines.test)
                implementation(libs.kotlin.serialization.json)
            }
        }
        getByName("iosArm64Main").dependencies {
            implementation(libs.ktor.client.darwin)
        }
        getByName("iosSimulatorArm64Main").dependencies {
            implementation(libs.ktor.client.darwin)
        }
    }
}
