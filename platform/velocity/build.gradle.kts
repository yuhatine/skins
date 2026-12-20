plugins {
    id("yuhaskin.shadow-conventions")
}

// Velocity 4.x requires Java 25 and its API is compiled for Java 25 (class file 69),
// so this module also targets Java 25 (unlike the Paper artifact, which must stay
// on Java 21 bytecode to run on Paper 1.21.x servers).
java {
    toolchain {
        languageVersion.set(JavaLanguageVersion.of(25))
    }
}

// The shared java-conventions plugin defaults to `--release 21`; override it here.
tasks.withType<JavaCompile>().configureEach {
    options.release.set(25)
}

dependencies {
    api(project(":api"))
    api(project(":common"))
    api(project(":storage"))

    compileOnly(libs.velocity.api)

    // Database pool + drivers are shaded so the proxy works without Maven.
    implementation(libs.hikaricp)
    runtimeOnly(libs.sqlite.jdbc)
    runtimeOnly(libs.mysql.connector)
    runtimeOnly(libs.postgresql)

    // PacketEvents Velocity module (bundled, unused until a packet-level fallback
    // is enabled; kept for parity with the Paper artifact).
    implementation(libs.packetevents.velocity)

    compileOnly(libs.snakeyaml)
    compileOnly(libs.gson)

    testImplementation(libs.snakeyaml)
}

tasks.processResources {
    val props = mapOf("version" to project.version.toString())
    inputs.properties(props)
    filesMatching(listOf("velocity-plugin.json")) {
        expand(props)
    }
}

tasks.shadowJar {
    archiveFileName.set("YuhaSkins-Velocity-${project.version}.jar")
    // Server/proxy classes and Adventure must never be bundled: Velocity provides
    // them and the plugin classloader is child-first (duplicate Adventure classes
    // would break Component identity with the proxy).
    dependencies {
        exclude(dependency("net.kyori:adventure-api:.*"))
        exclude(dependency("net.kyori:adventure-key:.*"))
        exclude(dependency("net.kyori:adventure-text-.*"))
        exclude(dependency("com.google.code.gson:.*"))
        // checker-qual is annotation-only and never required at runtime.
        exclude(dependency("org.checkerframework:.*"))
        exclude(dependency("com.velocitypowered:velocity-api:.*"))
    }
}

tasks.named<Jar>("jar") {
    enabled = false
}

// velocity-api 4.4.1 declares JVM 25 compatibility. When Gradle itself runs on a
// JDK 21 daemon (CI matrix) the resolvable configurations would otherwise be
// matched against JVM 21 and fail to resolve; pin the attribute to 25.
val velocityJvmVersion = org.gradle.api.attributes.Attribute.of("org.gradle.jvm.version", Int::class.javaObjectType)
configurations.configureEach {
    if (isCanBeResolved) {
        attributes {
            attribute(velocityJvmVersion, 25)
        }
    }
}
