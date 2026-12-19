import org.gradle.api.plugins.JavaPlugin

plugins {
    base
}

allprojects {
    group = "cv.yuhatine.skins"
    version = providers.gradleProperty("version").get()
}

// Shared test dependencies for every module (conventions cannot access the
// version catalog from the build-logic included build).
val testLibs = extensions.getByType<VersionCatalogsExtension>().named("libs")

subprojects {
    plugins.withType<JavaPlugin> {
        dependencies {
            add("testImplementation", testLibs.findLibrary("junit-jupiter").get())
            add("testRuntimeOnly", testLibs.findLibrary("junit-platform-launcher").get())
            add("testImplementation", testLibs.findLibrary("assertj").get())
        }
    }
}
