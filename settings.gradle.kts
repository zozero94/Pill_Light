pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

plugins {
    id("org.gradle.toolchains.foojay-resolver-convention") version "1.0.0"
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.PREFER_SETTINGS)
    repositories {
        google()
        mavenCentral()
    }
}

rootProject.name = "PillLight"

val isIosOnly = providers.gradleProperty("iosOnly").map(String::toBoolean).getOrElse(false)
if (!isIosOnly) {
    include(":app")
}

include(":core:model")
include(":core:mvi")
include(":core:designsystem")
include(":core:testing")
include(":domain")
include(":data")
include(":feature:onboarding")
include(":feature:home")
include(":feature:my-bags")
include(":feature:camera")
include(":feature:dur-result")
include(":feature:medicine-search")
include(":feature:settings")
include(":feature:alarm-alert")
include(":feature:debug")
include(":shared")
