package net.nemerosa.ontrack.model.security

import org.springframework.security.access.AccessDeniedException

/**
 * Refusal of an action to a read-only user: authenticated through a read-only token, or narrowed by
 * the code, see [ReadOnlyStatus].
 *
 * It is an [AccessDeniedException], so that it is handled as any other refusal, but its message
 * always says why. A refusal creates no audit or event entry: nothing happened.
 */
class ReadOnlyTokenException(message: String) : AccessDeniedException(message) {

    companion object {

        private fun refusal(readOnly: ReadOnlyStatus, action: String) =
            ReadOnlyTokenException("${readOnly.subject} may not $action")

        private fun refusal(tokenName: String, action: String) = refusal(ReadOnlyStatus.token(tokenName), action)

        /**
         * The function is not in the allowlist of the [policy][ReadOnlyTokenPolicy].
         */
        fun function(readOnly: ReadOnlyStatus, fn: Class<*>) = refusal(readOnly, "use ${fn.simpleName}")

        /**
         * The GraphQL document names a mutation.
         */
        fun mutation(readOnly: ReadOnlyStatus) = refusal(readOnly, "run a mutation")

        /**
         * The REST call is not a read.
         */
        fun request(readOnly: ReadOnlyStatus, method: String, path: String) =
            refusal(readOnly, "call $method $path")

        /**
         * The read-only user asks for a token.
         */
        fun tokenGeneration(readOnly: ReadOnlyStatus) = refusal(readOnly, "generate a token")

        /**
         * The function is not in the allowlist of the [policy][ReadOnlyTokenPolicy].
         */
        fun function(tokenName: String, fn: Class<*>) = refusal(tokenName, "use ${fn.simpleName}")

        /**
         * The GraphQL document names a mutation.
         */
        fun mutation(tokenName: String) = refusal(tokenName, "run a mutation")

        /**
         * The REST call is not a read.
         *
         * @param method HTTP method of the call
         * @param path Path of the call
         */
        fun request(tokenName: String, method: String, path: String) = refusal(tokenName, "call $method $path")

        /**
         * The token is used to generate another token.
         */
        fun tokenGeneration(tokenName: String) = refusal(tokenName, "generate a token")
    }

}
