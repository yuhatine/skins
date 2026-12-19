plugins {
    id("yuhaskin.shadow-conventions")
}

// Velocity 4.x runs on Java 25; its API is compiled for Java 25 (class file 69).
// We compile with the JDK 25 toolchain and emit Java 21 bytecode (class file 65),
// which runs on the Java 25 runtime required by Velocity.
java {
    toolchain {
        languageVersion.set(JavaLanguageVersion.of(25))
    }
}

tasks.withType<JavaCompile>().configureEach {
    options.release.set(21)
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
        exclude(dependency("com.velocitypowered:velocity-api:.*"))
    }
}

tasks.named<Jar>("jar") {
    enabled = false
}

// velocity-api 4.4.1 declares JVM 25 compatibility, but we emit Java 21 bytecode
// (`release 21`) so the dependency attribute must be relaxed for this module.
val velocityJvmVersion = org.gradle.api.attributes.Attribute.of("org.gradle.jvm.version", Int::class.javaObjectType)
configurations.configureEach {
    if (isCanBeResolved) {
        attributes {
            attribute(velocityJvmVersion, 25)
        }
    }
}
