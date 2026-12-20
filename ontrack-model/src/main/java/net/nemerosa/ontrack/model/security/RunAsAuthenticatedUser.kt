package net.nemerosa.ontrack.model.security

import org.springframework.security.core.Authentication
import org.springframework.security.core.authority.AuthorityUtils

/**
 * The administrator the system runs as, from the context of a user if any.
 *
 * Every function is granted. Run from a [read-only][AuthenticatedUser.readOnly] context, it stays
 * read-only: the functions are all granted (the reads rely on `asAdmin`), but the mutations, the
 * REST writes and the token generation are still refused on entry.
 *
 * @property authenticatedUser User whose context the system runs from, if any
 */
class RunAsAuthenticatedUser private constructor(
    val authenticatedUser: AuthenticatedUser?,
    override val readOnly: ReadOnlyStatus?,
) : AuthenticatedUser {

    override val account: Account? = authenticatedUser?.account

    override fun isGranted(fn: Class<out GlobalFunction>): Boolean = true

    override fun isGranted(projectId: Int, fn: Class<out ProjectFunction>): Boolean = true

    override fun getName(): String = authenticatedUser?.name ?: "admin"

    override val groups: List<AuthorizedGroup> =
        authenticatedUser?.groups ?: emptyList()

    override val assignedGroups: List<AccountGroup> = authenticatedUser?.assignedGroups ?: emptyList()
    override val mappedGroups: List<AccountGroup> = authenticatedUser?.mappedGroups ?: emptyList()
    override val idpGroups: List<String> = authenticatedUser?.idpGroups ?: emptyList()

    companion object {

        /**
         * @param authenticatedUser User whose context the system runs from, if any
         * @param readOnly Read-only status of the context, by default the one of [authenticatedUser]
         */
        fun runAsUser(
            authenticatedUser: AuthenticatedUser?,
            readOnly: ReadOnlyStatus? = authenticatedUser?.readOnly,
        ) = RunAsAuthenticatedUser(
            authenticatedUser = authenticatedUser,
            readOnly = readOnly,
        )

        /**
         * Authentication of the administrator the system runs as.
         *
         * @param authenticatedUser User whose context the system runs from, if any
         * @param actor Actor of the system, see [Actor.runAs]
         * @param readOnly Read-only status of the context, by default the one of [authenticatedUser]
         */
        fun authentication(
            authenticatedUser: AuthenticatedUser?,
            actor: Actor,
            readOnly: ReadOnlyStatus? = authenticatedUser?.readOnly,
        ): Authentication {
            return AuthenticatedUserAuthentication(
                authenticatedUser = runAsUser(authenticatedUser, readOnly),
                authorities = AuthorityUtils.createAuthorityList(SecurityRole.ADMINISTRATOR.name),
                actor = actor,
            )
        }

    }

}