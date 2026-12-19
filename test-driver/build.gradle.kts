plugins {
    id("yuhaskin.java-conventions")
}

dependencies {
    compileOnly(libs.paper.api)
    compileOnly(project(":api"))
}

tasks.processResources {
    val props = mapOf("version" to project.version.toString())
    inputs.properties(props)
    filesMatching(listOf("plugin.yml")) {
        expand(props)
    }
}
