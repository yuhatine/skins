pluginManagement {
    repositories {
        gradlePluginPortal()
        mavenCentral()
    }
}

plugins {
    id("org.gradle.toolchains.foojay-resolver-convention") version "1.0.0"
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.PREFER_SETTINGS)
    repositories {
        mavenCentral()
        maven("https://repo.papermc.io/repository/maven-public/")
        maven("https://repo.codemc.io/repository/maven-releases/")
        maven("https://repo.extendedclip.com/releases/")
        maven("https://repo.opencollab.dev/main/")
    }
}

rootProject.name = "yuhaskins"

// Paper platform modules live on `master`; Velocity modules live on the `velo` branch.
// Version branches merge both.
include(":api", ":common", ":storage", ":platform:paper", ":platform:velocity", ":test-driver")
includeBuild("build-logic")
