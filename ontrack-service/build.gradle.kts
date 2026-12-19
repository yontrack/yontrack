plugins {
    `java-library`
}

dependencies {
    implementation("org.springframework.boot:spring-boot-starter-actuator")
    implementation("org.springframework.boot:spring-boot-starter-cache")
    implementation(project(":ontrack-model"))
    implementation(project(":ontrack-repository"))
    implementation(project(":ontrack-extension-api"))
    implementation(project(":ontrack-extension-support"))
    implementation(project(":ontrack-job"))
    implementation("org.springframework.security:spring-security-core")
    implementation("org.springframework.security:spring-security-config")
    implementation("org.springframework.security:spring-security-oauth2-jose")
    implementation("org.slf4j:slf4j-api")
    implementation("commons-io:commons-io")
    implementation("org.apache.commons:commons-lang3")
    implementation("org.jgrapht:jgrapht-core")
    // CSV export of the events
    implementation("com.opencsv:opencsv")
    implementation("com.github.ben-manes.caffeine:caffeine")
    implementation("org.flywaydb:flyway-core")
    implementation("org.springframework.boot:spring-boot-flyway")
    // Job scheduler, clustered through the database (#2077)
    implementation("org.springframework.boot:spring-boot-starter-quartz")
    // Validation of the view of a widget definition (#2231)
    implementation("com.networknt:json-schema-validator")

    runtimeOnly("org.hibernate.validator:hibernate-validator")

    testImplementation(testFixtures(project(":ontrack-it-utils")))
    testImplementation(testFixtures(project(":ontrack-common")))
    testImplementation(testFixtures(project(":ontrack-model")))
    testImplementation(testFixtures(project(":ontrack-extension-api")))

    // The searchPerfTest drives the repository directly
    testImplementation(project(":ontrack-repository-impl"))
    testImplementation(project(":ontrack-repository-support"))
    testRuntimeOnly("io.micrometer:micrometer-registry-prometheus")

}
