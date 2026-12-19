plugins {
    id("yuhaskin.java-conventions")
    id("com.gradleup.shadow")
}

tasks.named<com.github.jengelman.gradle.plugins.shadow.tasks.ShadowJar>("shadowJar") {
    archiveClassifier.set("")
    mergeServiceFiles()
    // Reproducible archives: fixed timestamps, stable entry order.
    isPreserveFileTimestamps = false
    isReproducibleFileOrder = true
}

tasks.named("assemble") {
    dependsOn("shadowJar")
}
