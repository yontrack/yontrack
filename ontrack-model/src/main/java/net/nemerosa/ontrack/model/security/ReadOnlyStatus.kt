package net.nemerosa.ontrack.model.security

import com.fasterxml.jackson.annotation.JsonIgnore
import com.fasterxml.jackson.annotation.JsonInclude
import java.io.Serializable

/**
 * Why a user is read-only. Its rights are those of its account, intersected with the
 * [read-only token policy][ReadOnlyTokenPolicy], and every GraphQL mutation, REST write and token
 * generation is refused.
 *
 * A user is read-only either because it authenticated with a read-only token, or because the code
 * narrowed the current user itself ([SecurityService.asReadOnly]), with no token involved.
 *
 * It travels with the queued messages, so that work resumed on another replica stays read-only.
 *
 * @property tokenName Name of the read-only token the call authenticated with, `null` when the
 * current user was [narrowed][NARROWED] by the code
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
data class ReadOnlyStatus(
    val tokenName: String? = null,
) : Serializable {

    /**
     * Who is refused, as the [refusals][ReadOnlyTokenException] name it.
     */
    @get:JsonIgnore
    val subject: String
        get() = tokenName?.let { "read-only token '$it'" } ?: "read-only context"

    companion object {

        /**
         * The current user, narrowed to read-only by the code, see [SecurityService.asReadOnly].
         */
        val NARROWED = ReadOnlyStatus()

        /**
         * Authenticated through the read-only token named [name].
         */
        fun token(name: String) = ReadOnlyStatus(tokenName = name)
    }
}
