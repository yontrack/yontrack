plugins {
    `java-library`
}

dependencies {
    api("org.springframework.amqp:spring-amqp")
    api("org.springframework.amqp:spring-rabbit")

    // RabbitMQ starter. Since Boot 4.2, `spring-boot-starter-amqp` is the generic AMQP 1.0 one (#2262)
    implementation("org.springframework.boot:spring-boot-starter-rabbitmq")
    implementation("org.springframework:spring-messaging")
    implementation(project(":ontrack-model"))
    implementation(project(":ontrack-job"))
}