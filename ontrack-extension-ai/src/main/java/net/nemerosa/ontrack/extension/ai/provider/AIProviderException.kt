package net.nemerosa.ontrack.extension.ai.provider

import net.nemerosa.ontrack.common.BaseException

/**
 * Failure of a call to the model: the turn fails with it.
 *
 * Each kind of failure has its own class, so that the engine can tell them apart. The message is
 * meant to be shown: it names the provider kind, and the model when it matters, but never a
 * credential - nor the body of the provider's answer, which is not ours to vouch for.
 * The error of the SDK is kept as the cause, for the logs.
 */
abstract class AIProviderException(message: String, cause: Exception? = null) : BaseException(cause, message)

/**
 * The provider refused the credentials, or denied the access to the model.
 */
class AIProviderAuthenticationException(message: String, cause: Exception? = null) :
    AIProviderException(message, cause) {
    constructor(kind: String, status: Int?, cause: Exception?) : this(
        "The $kind provider refused the credentials, or denied the access to the model${status.suffix()}. " +
                "Check the credentials of the provider and their rights.",
        cause
    )
}

/**
 * The provider rejected the call because of a rate limit or a quota.
 */
class AIProviderRateLimitException(kind: String, status: Int?, cause: Exception?) : AIProviderException(
    "The $kind provider rejected the call because of a rate limit or a quota${status.suffix()}. Try again later.",
    cause
)

/**
 * The provider does not know the model.
 */
class AIProviderUnknownModelException(kind: String, model: String, status: Int?, cause: Exception?) :
    AIProviderException(
        "The $kind provider does not know the model `$model`${status.suffix()}. " +
                "Check ontrack.config.extension.ai.models.",
        cause
    )

/**
 * The call did not complete in time.
 */
class AIProviderTimeoutException(kind: String, cause: Exception?) : AIProviderException(
    "The call to the $kind provider timed out (ontrack.config.extension.ai.timeout).",
    cause
)

/**
 * Any other failure of the call.
 */
class AIProviderCallException(kind: String, status: Int?, cause: Exception?) : AIProviderException(
    "The call to the $kind provider failed${status.suffix()}.",
    cause
)

private fun Int?.suffix() = this?.let { " (HTTP $it)" } ?: ""
