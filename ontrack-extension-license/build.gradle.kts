plugins {
    `java-library`
    `java-test-fixtures`
}

dependencies {
    api(project(":ontrack-extension-support"))
    api(project(":ontrack-ui-support"))

    implementation(project(":ontrack-ui-graphql"))

    testImplementation(testFixtures(project(":ontrack-it-utils")))

    testRuntimeOnly(project(":ontrack-service"))
    testRuntimeOnly(project(":ontrack-repository-impl"))
}

// The public compose/docker-compose.yml must not ship a licence key (#2211). ComposeLicenseKeyTest reads a
// file of another directory, which is not an input of `test` by default: declared here, so that the build
// cache never skips the test after a change to the compose file.
val composeFile = rootProject.file("compose/docker-compose.yml")
tasks.named<Test>("test") {
    inputs.file(composeFile).withPathSensitivity(PathSensitivity.RELATIVE).withPropertyName("composeFile")
    systemProperty("ontrack.test.compose-file", composeFile.absolutePath)
}
