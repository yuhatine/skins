/**
 * Release conventions: exposes the `verifyReleaseMetadata` task (version must agree
 * across gradle.properties, plugin.yml, CHANGELOG.md and the Velocity descriptor).
 *
 * Registered inside a precompiled plugin so the task class lives on the plugin
 * classpath — referencing build-logic classes directly from a module build script
 * fails on a clean CI checkout.
 */
tasks.register("verifyReleaseMetadata", cv.yuhatine.build.VerifyReleaseMetadataTask::class.java) {
    group = "verification"
    description = "Checks that the release version is consistent across all metadata."
    version.set(project.version.toString())
    gradleProperties.set(rootProject.layout.projectDirectory.file("gradle.properties"))
    pluginYml.set(layout.projectDirectory.file("src/main/resources/plugin.yml"))
    changelog.set(rootProject.layout.projectDirectory.file("CHANGELOG.md"))
    val velocityDescriptor =
        rootProject.layout.projectDirectory.file("platform/velocity/src/main/resources/velocity-plugin.json")
    if (velocityDescriptor.asFile.exists()) {
        this.velocityDescriptor.set(velocityDescriptor)
    }
}
