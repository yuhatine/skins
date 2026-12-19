plugins {
    id("yuhaskin.java-conventions")
}

dependencies {
    api(project(":api"))

    // Provided at runtime by the platform servers (Paper bundles all of these).
    compileOnly(libs.adventure.api)
    compileOnly(libs.adventure.text.minimessage)
    compileOnly(libs.adventure.text.serializer.legacy)
    compileOnly(libs.gson)
    compileOnly(libs.snakeyaml)

    // Unit tests need real implementations on the test classpath.
    testImplementation(libs.adventure.api)
    testImplementation(libs.adventure.text.minimessage)
    testImplementation(libs.adventure.text.serializer.legacy)
    testImplementation(libs.adventure.text.serializer.plain)
    testImplementation(libs.gson)
    testImplementation(libs.snakeyaml)
}
