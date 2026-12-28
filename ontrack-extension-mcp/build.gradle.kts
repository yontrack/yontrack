plugins {
    `java-library`
}

description = "MCP server: Yontrack serves the Model Context Protocol itself, as the calling user (ADR 0026)."

dependencies {
    api(project(":ontrack-extension-support"))

    implementation(project(":ontrack-extension-ai"))
    implementation(project(":ontrack-extension-license"))
    implementation(project(":ontrack-ui-graphql"))
    // The storage of the authorization server of the MCP clients (#2314)
    implementation(project(":ontrack-repository-support"))

    // The official MCP Java SDK (#2303, ADR 0026): its core and its Jackson 3 mapper, at the version
    // the WebMVC transport of the Spring AI BOM is built on, plus that transport. Never a
    // `spring-ai-starter-*` nor a `spring-ai-autoconfigure-*`: the server is wired by hand.
    implementation("io.modelcontextprotocol.sdk:mcp-core")
    implementation("io.modelcontextprotocol.sdk:mcp-json-jackson3") {
        // It brings json-schema-validator 3.0.8, which lifts Jackson past the Spring Boot BOM: the
        // one of the build (3.0.6, through ontrack-extension-ai) is used instead. The input of the
        // tools is validated by AIToolRegistry anyway.
        exclude(group = "com.networknt")
    }
    implementation("org.springframework.ai:mcp-spring-webmvc")
    implementation("org.springframework:spring-webmvc")
    // The form body of the token and revocation endpoints, apart from the query string (#2314)
    compileOnly("jakarta.servlet:jakarta.servlet-api")

    testImplementation(project(":ontrack-test-utils"))
    testImplementation(testFixtures(project(":ontrack-it-utils")))
    testImplementation(testFixtures(project(":ontrack-ui-graphql")))
    testImplementation(project(":ontrack-extension-general"))

    testRuntimeOnly(project(":ontrack-service"))
    testRuntimeOnly(project(":ontrack-repository-impl"))
}
