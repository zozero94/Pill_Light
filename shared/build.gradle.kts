import com.android.build.gradle.LibraryExtension
import org.jetbrains.kotlin.gradle.dsl.KotlinVersion

plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.compose.multiplatform)
    kotlin("plugin.compose")
    alias(libs.plugins.ksp)
}

val isIosOnly = providers.gradleProperty("iosOnly").map(String::toBoolean).getOrElse(false)

if (!isIosOnly) {
    apply(plugin = libs.plugins.android.library.get().pluginId)
    extensions.configure<LibraryExtension>("android") {
        namespace = "zero.friends.pilllight.shared"
        compileSdk = libs.versions.compileSdk.get().toInt()
        defaultConfig { minSdk = libs.versions.minSdk.get().toInt() }
        compileOptions {
            sourceCompatibility = JavaVersion.VERSION_21
            targetCompatibility = JavaVersion.VERSION_21
        }
    }
}

kotlin {
    compilerOptions {
        languageVersion.set(KotlinVersion.KOTLIN_2_4)
        apiVersion.set(KotlinVersion.KOTLIN_2_4)
        freeCompilerArgs.add("-Xexpect-actual-classes")
        optIn.add("kotlinx.cinterop.ExperimentalForeignApi")
    }
    jvmToolchain(21)
    if (!isIosOnly) androidTarget()
    listOf(iosArm64(), iosSimulatorArm64()).forEach { iosTarget ->
        iosTarget.binaries.framework {
            baseName = "PillLightShared"
            isStatic = true
            freeCompilerArgs += listOf(
                "-Xoverride-konan-properties=disablePhases=CastsOptimization",
            )
        }
    }

    sourceSets {
        commonMain.dependencies {
            api(project(":core:model"))
            api(project(":core:mvi"))
            api(project(":core:designsystem"))
            api(project(":domain"))
            api(project(":data"))
            implementation(project(":feature:onboarding"))
            implementation(project(":feature:home"))
            implementation(project(":feature:my-bags"))
            implementation(project(":feature:camera"))
            implementation(project(":feature:dur-result"))
            implementation(project(":feature:medicine-search"))
            implementation(project(":feature:settings"))
            implementation(project(":feature:debug"))
            api(project(":feature:alarm-alert"))
            implementation(libs.compose.multiplatform.runtime)
            implementation(libs.compose.multiplatform.foundation)
            implementation(libs.compose.multiplatform.material)
            implementation(libs.compose.multiplatform.ui)
            implementation(libs.androidx.lifecycle.viewmodel.compose)
            implementation(libs.kotlin.inject.runtime)
        }
        commonTest.dependencies {
            implementation(kotlin("test"))
            implementation(project(":core:testing"))
            implementation(libs.kotlin.coroutines.test)
        }
        if (!isIosOnly) {
            androidUnitTest.dependencies {
                implementation(libs.androidx.room.runtime)
                implementation(libs.androidx.sqlite.bundled)
                implementation(libs.robolectric)
            }
        }
    }
}

dependencies {
    if (!isIosOnly) {
        add("kspAndroid", libs.kotlin.inject.compiler.ksp)
    }

    add("kspIosArm64", libs.kotlin.inject.compiler.ksp)
    add("kspIosSimulatorArm64", libs.kotlin.inject.compiler.ksp)
}
