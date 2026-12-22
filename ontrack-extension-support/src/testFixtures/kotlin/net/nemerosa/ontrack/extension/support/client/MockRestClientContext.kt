package net.nemerosa.ontrack.extension.support.client

interface MockRestClientContext {

    /**
     * Posting JSON
     */
    fun onPostJson(
        uri: String,
        body: Any,
        outcome: MockRestClientOutcome,
    )

    /**
     * Getting some JSON
     */
    fun onGetJson(
        uri: String,
        parameters: Map<String, String>,
        outcome: MockRestClientOutcome,
        expectedHeaders: Map<String, String> = emptyMap(),
    )

    /**
     * Checks that all calls have been realized.
     */
    fun verify()

    fun close()
}