plugins {
    id("yuhaskin.java-conventions")
}

dependencies {
    api(project(":common"))
    api(project(":api"))

    // Provided at runtime by Paper (`libraries:`) or bundled in the Velocity jar.
    compileOnly(libs.hikaricp)
    compileOnly(libs.sqlite.jdbc)
    compileOnly(libs.mysql.connector)
    compileOnly(libs.postgresql)
    compileOnly(libs.gson)

    testImplementation(libs.hikaricp)
    testImplementation(libs.sqlite.jdbc)
    testImplementation(libs.mysql.connector)
    testImplementation(libs.postgresql)
    testImplementation(libs.gson)

    testImplementation("org.testcontainers:mysql:1.21.4")
    testImplementation("org.testcontainers:postgresql:1.21.4")
    testImplementation("org.testcontainers:junit-jupiter:1.21.4")
}
