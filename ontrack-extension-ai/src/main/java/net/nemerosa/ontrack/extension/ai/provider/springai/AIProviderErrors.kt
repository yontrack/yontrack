package net.nemerosa.ontrack.extension.ai.provider.springai

import net.nemerosa.ontrack.extension.ai.provider.AIProviderAuthenticationException
import net.nemerosa.ontrack.extension.ai.provider.AIProviderCallException
import net.nemerosa.ontrack.extension.ai.provider.AIProviderException
import net.nemerosa.ontrack.extension.ai.provider.AIProviderRateLimitException
import net.nemerosa.ontrack.extension.ai.provider.AIProviderTimeoutException
import net.nemerosa.ontrack.extension.ai.provider.AIProviderUnknownModelException
import java.io.InterruptedIOException
import java.net.http.HttpTimeoutException
import java.util.concurrent.TimeoutException

/**
 * Kind of failure of a call.
 */
enum class AIProviderFailure {
    AUTHENTICATION,
    RATE_LIMIT,
    UNKNOWN_MODEL,
    TIMEOUT,
    OTHER;

    companion object {
        /**
         * The failure meant by an HTTP status, the same for every provider.
         */
        fun ofStatus(status: Int): AIProviderFailure = when (status) {
            401, 403 -> AUTHENTICATION
            404 -> UNKNOWN_MODEL
            408, 504 -> TIMEOUT
            429 -> RATE_LIMIT
            else -> OTHER
        }
    }
}

/**
 * What an SDK error says.
 *
 * @property status HTTP status of the answer, if there was one
 * @property failure Kind of failure
 */
data class AIProviderError(
    val status: Int?,
    val failure: AIProviderFailure = status?.let { AIProviderFailure.ofStatus(it) } ?: AIProviderFailure.OTHER,
)

/**
 * Reads an error of the SDK of a provider kind: null when the error is not one of the SDK.
 */
fun interface AIProviderErrorClassifier {
    fun classify(error: Throwable): AIProviderError?
}

/**
 * Turns any error of a call into an [AIProviderException], with no secret in its message.
 *
 * The cause chain is walked: an [AIProviderException] already there (raised by a token supplier
 * called by the SDK, for example) is the failure, then the first error the [classifier] reads, then
 * any timeout of the JDK or of an HTTP client.
 */
class AIProviderErrors(
    private val kind: String,
    private val classifier: AIProviderErrorClassifier,
) {

    fun map(model: String, error: Exception): AIProviderException {
        val chain = generateSequence<Throwable>(error) { it.cause.takeIf { cause -> cause !== it } }
            .take(MAX_DEPTH)
            .toList()
        chain.filterIsInstance<AIProviderException>().firstOrNull()?.let { return it }
        val details = chain.firstNotNullOfOrNull { classifier.classify(it) }
            ?: if (chain.any { isTimeout(it) }) {
                AIProviderError(status = null, failure = AIProviderFailure.TIMEOUT)
            } else {
                AIProviderError(status = null)
            }
        val status = details.status
        return when (details.failure) {
            AIProviderFailure.AUTHENTICATION -> AIProviderAuthenticationException(kind, status, error)
            AIProviderFailure.RATE_LIMIT -> AIProviderRateLimitException(kind, status, error)
            AIProviderFailure.UNKNOWN_MODEL -> AIProviderUnknownModelException(kind, model, status, error)
            AIProviderFailure.TIMEOUT -> AIProviderTimeoutException(kind, error)
            AIProviderFailure.OTHER ->
                // An SDK error with no status, wrapping a timeout
                if (status == null && chain.any { isTimeout(it) }) {
                    AIProviderTimeoutException(kind, error)
                } else {
                    AIProviderCallException(kind, status, error)
                }
        }
    }

    private fun isTimeout(error: Throwable) =
        error is InterruptedIOException // SocketTimeoutException, OkHttp's call timeout
                || error is HttpTimeoutException
                || error is TimeoutException

    companion object {
        private const val MAX_DEPTH = 16
    }
}
