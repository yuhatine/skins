plugins {
    id("yuhaskin.shadow-conventions")
}

dependencies {
    api(project(":api"))
    api(project(":common"))
    api(project(":storage"))

    // Platform APIs (provided by Paper at runtime)
    compileOnly(libs.paper.api)
    compileOnly(libs.placeholderapi)
    compileOnly(libs.floodgate.api)
    compileOnly(libs.geyser.api)

    // PacketEvents is bundled (not on Maven Central, so Paper's `libraries:`
    // loader cannot resolve it). Shaded unrelocated on purpose: PE is designed
    // for bundling via PacketEvents.setAPI(...).
    implementation(libs.packetevents.spigot)

    // Database pool + JDBC drivers are shaded so the plugin works offline and on
    // every backend without Paper's Maven `libraries:` download. Only the driver of
    // the configured backend is ever loaded (Hikari sets driverClassName lazily).
    implementation(libs.hikaricp)
    runtimeOnly(libs.sqlite.jdbc)
    runtimeOnly(libs.mysql.connector)
    runtimeOnly(libs.postgresql)

    compileOnly(libs.snakeyaml)
    compileOnly(libs.adventure.api)
    compileOnly(libs.adventure.text.minimessage)
    compileOnly(libs.adventure.text.serializer.legacy)
    compileOnly(libs.gson)

    testImplementation(libs.paper.api)
    testImplementation(libs.snakeyaml)
    testImplementation(libs.adventure.api)
    testImplementation(libs.adventure.text.minimessage)
    testImplementation(libs.adventure.text.serializer.legacy)
    testImplementation(libs.gson)
}

// Expand the plugin version into plugin.yml
tasks.processResources {
    val props = mapOf("version" to project.version.toString())
    inputs.properties(props)
    filesMatching(listOf("plugin.yml")) {
        expand(props)
    }
}

tasks.shadowJar {
    archiveFileName.set("YuhaSkins-Paper-${project.version}.jar")
    // Server classes must never be bundled. Adventure and Gson are provided by
    // the server (the plugin classloader is child-first, so bundling a second copy
    // would make our Components a different class than the server's on 26.x).
    dependencies {
        exclude(dependency("net.kyori:adventure-api:.*"))
        exclude(dependency("net.kyori:adventure-key:.*"))
        exclude(dependency("net.kyori:adventure-text-.*"))
        exclude(dependency("com.google.code.gson:.*"))
        // checker-qual is annotation-only and never required at runtime.
        exclude(dependency("org.checkerframework:.*"))
        exclude(dependency("io.papermc.paper:paper-api:.*"))
        exclude(dependency("com.velocitypowered:velocity-api:.*"))
    }
}

tasks.named<Jar>("jar") {
    // The shadow jar is the deployable artifact.
    enabled = false
}

// ---------------------------------------------------------------------------
// API-drift guard: recompile every main source against the NEWEST paper-api
// with a Java 25 toolchain and `--release 21` (bytecode 65). Catches APIs that
// exist in 1.21.11 but were removed/changed in 26.x (or vice versa) before a
// runtime smoke test would.
// ---------------------------------------------------------------------------
val paperModern: Configuration by configurations.creating
dependencies {
    paperModern(libs.paper.api.modern)
    paperModern(libs.placeholderapi)
    paperModern(libs.floodgate.api)
    paperModern(libs.geyser.api)
    paperModern(libs.packetevents.spigot)
}

val compatCompile by tasks.registering(JavaCompile::class) {
    group = "verification"
    description = "Compiles main sources against the newest paper-api to detect API drift."
    source = sourceSets.main.get().allJava
    // One paper-api only: the newest one, plus our own classes (api/common/storage).
    val ownClasses = sourceSets.main.get().output
    val projectClasses = configurations.compileClasspath.get().filter { file ->
        !file.name.startsWith("paper-api-1.21.11") && !file.name.startsWith("paper-api-26")
    }
    classpath = paperModern + ownClasses + projectClasses
    options.release.set(21)
    options.encoding = "UTF-8"
    options.compilerArgs.add("-Xlint:-options")
    javaCompiler.set(javaToolchains.compilerFor {
        languageVersion.set(JavaLanguageVersion.of(25))
    })
    destinationDirectory.set(layout.buildDirectory.dir("compat-classes"))
}

// ---------------------------------------------------------------------------
// Release preflight: version must agree across gradle.properties, plugin.yml
// (interpolated from ${version}), CHANGELOG.md and (if present) the Velocity
// descriptor. Used by .github/workflows/release.yml. It is a plain task that
// opts out of the configuration cache (it only runs during releases).
// ---------------------------------------------------------------------------
val verifyReleaseMetadata by tasks.registering {
    group = "verification"
    description = "Checks that the release version is consistent across all metadata."
    notCompatibleWithConfigurationCache("Release preflight only runs in the release workflow")
    val expectedVersion = project.version.toString()
    val propsFile = rootProject.layout.projectDirectory.file("gradle.properties").asFile
    val pluginYmlFile = layout.projectDirectory.file("src/main/resources/plugin.yml").asFile
    val changelogFile = rootProject.layout.projectDirectory.file("CHANGELOG.md").asFile
    val velocityDescriptorFile =
        rootProject.layout.projectDirectory.file("platform/velocity/src/main/resources/velocity-plugin.json").asFile
    doLast {
        val propsVersion = propsFile.readLines()
            .firstOrNull { it.startsWith("version=") }?.substringAfter("=")?.trim()
            ?: error("gradle.properties has no version=")
        require(propsVersion == expectedVersion) {
            "gradle.properties version ($propsVersion) != project version ($expectedVersion)"
        }
        val pluginText = pluginYmlFile.readText()
        require(pluginText.contains("\${version}")) { "plugin.yml must interpolate \${version}" }
        val changelogText = changelogFile.readText()
        require(changelogText.contains("[$expectedVersion]")) {
            "CHANGELOG.md has no section for $expectedVersion"
        }
        if (velocityDescriptorFile.exists()) {
            val veloText = velocityDescriptorFile.readText().replace("\${version}", expectedVersion)
            require(veloText.contains("\"version\": \"$expectedVersion\"")) {
                "velocity-plugin.json version does not match $expectedVersion"
            }
        }
        println("Release metadata consistent for $expectedVersion")
    }
}
