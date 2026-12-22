# Mocking REST clients

When a service uses a `RestClient` for its communication with an external service, the communication
must be simulated ("mocked") to allow for testing.

A `RestClient` cannot be mocked once built: `MockRestServiceServer` binds to its **builder**, before
`build()`. Build the client from `restClientBuilder()` (`ontrack-extension-support`), bind the server,
then build:

```kotlin
@Test
fun buildNumbers() {
    val builder = restClientBuilder()
    val server = MockRestServiceServer.bindTo(builder).build()

    val client = ArtifactoryClientImpl(builder.build())

    server.expect(once(), requestTo("/api/build/PROJECT")).andExpect(method(HttpMethod.GET))
        .andRespond(
            withSuccess(
                mapOf(
                    "buildsNumbers" to listOf(
                        mapOf(
                            "uri" to "/1"
                        ),
                        mapOf(
                            "uri" to "/2"
                        )
                    )
                ).asJson().asJsonString(),
                MediaType.APPLICATION_JSON
            )
        )

    assertEquals(
        listOf("1", "2"),
        client.getBuildNumbers("PROJECT")
    )

    server.verify()
}
```

A client which builds its `RestClient` itself exposes the builder as an `internal` property and
builds the client lazily from it, so that a test binds the server before the first call
(`DefaultBitbucketCloudClient.templateBuilder`, `DefaultGitLabClient.templateBuilder`).

> NOTE: while this is good enough for unit tests, when doing more complex scenarios, it may be useful
> to use the `MockRestClientProvider` component in an integration test (see `JiraLinkNotificationChannelIT` for
> an example).
