plugins {
    `java-library`
}

description = "AI assistant: the backend calls a model, through a provider chosen by the deployer (ADR 0025)."

dependencies {
    api(project(":ontrack-extension-support"))

    implementation(project(":ontrack-extension-license"))
    implementation(project(":ontrack-ui-graphql"))
    implementation(project(":ontrack-extension-queue"))
    implementation(project(":ontrack-repository-support"))
    // The ceiling of the write modes of the agents, through CasC
    implementation(project(":ontrack-extension-casc"))
    // Validation of the input of the tools against their schemas
    implementation("com.networknt:json-schema-validator")

    // Spring AI 2.1.x (doc/dev-guide/backend/ai-spring-ai.md): the model modules only, never a
    // `spring-ai-starter-*` nor a `spring-ai-autoconfigure-*`, which would auto-configure chat models,
    // and not `spring-ai-client-chat`, since `ChatClient` is not used. The provider artefacts are
    // for the real providers (#2246).
    implementation("org.springframework.ai:spring-ai-model")
    implementation("org.springframework.ai:spring-ai-anthropic")
    implementation("com.anthropic:anthropic-java-foundry")
    implementation("org.springframework.ai:spring-ai-bedrock-converse")
    implementation("org.springframework.ai:spring-ai-openai")

    testImplementation(project(":ontrack-test-utils"))
    testImplementation(testFixtures(project(":ontrack-it-utils")))
    testImplementation(testFixtures(project(":ontrack-ui-graphql")))
    testImplementation(testFixtures(project(":ontrack-extension-casc")))
    // The release property, as the display name of the builds looked up
    testImplementation(project(":ontrack-extension-general"))

    testRuntimeOnly(project(":ontrack-service"))
    testRuntimeOnly(project(":ontrack-repository-impl"))
}
