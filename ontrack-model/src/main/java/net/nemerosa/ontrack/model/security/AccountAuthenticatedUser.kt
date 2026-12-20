package net.nemerosa.ontrack.model.security

/**
 * An authenticated account, with its authorisations and groups.
 *
 * For an agent, [authorisations] and [groups] are those of its **owner**, and every check is
 * narrowed by the [agent policy][AgentPolicy]: an agent never holds a function its owner does not
 * hold, nor a function the policy does not allow.
 *
 * Read-only - authenticated through a read-only token, or [narrowed] by the code - every check is
 * further narrowed by the [read-only token policy][ReadOnlyTokenPolicy].
 *
 * @property readOnly Why this user is read-only, `null` when it is not
 */
class AccountAuthenticatedUser(
    override val account: Account,
    val authorisations: Authorisations,
    override val groups: List<AuthorizedGroup>,
    override val assignedGroups: List<AccountGroup>,
    override val mappedGroups: List<AccountGroup>,
    override val idpGroups: List<String>,
    override val readOnly: ReadOnlyStatus? = null,
) : AuthenticatedUser {

    override fun isGranted(fn: Class<out GlobalFunction>): Boolean =
        isAllowedByAgentPolicy(fn) && isAllowedByReadOnlyToken(fn) &&
                (authorisations.isGranted(fn) || groups.any { it.isGranted(fn) })

    override fun isGranted(projectId: Int, fn: Class<out ProjectFunction>): Boolean =
        isAllowedByAgentPolicy(fn) && isAllowedByReadOnlyToken(fn) &&
                (authorisations.isGranted(projectId, fn) || groups.any { it.isGranted(projectId, fn) })

    /**
     * A person is not concerned by the agent policy.
     */
    fun isAllowedByAgentPolicy(fn: Class<*>): Boolean =
        !account.isAgent || AgentPolicy.isGranted(fn)

    /**
     * When not read-only, this policy does not apply.
     */
    private fun isAllowedByReadOnlyToken(fn: Class<*>): Boolean =
        readOnly == null || ReadOnlyTokenPolicy.isGranted(fn)

    /**
     * This user, narrowed to read-only: same account, same grants, intersected with the
     * [read-only token policy][ReadOnlyTokenPolicy]. Narrowing never widens: a user already
     * read-only is returned as is, keeping its token.
     *
     * @param readOnly Why the user is read-only
     */
    fun narrowed(readOnly: ReadOnlyStatus = ReadOnlyStatus.NARROWED): AccountAuthenticatedUser =
        if (this.readOnly != null) {
            this
        } else {
            AccountAuthenticatedUser(
                account = account,
                authorisations = authorisations,
                groups = groups,
                assignedGroups = assignedGroups,
                mappedGroups = mappedGroups,
                idpGroups = idpGroups,
                readOnly = readOnly,
            )
        }

    override fun getName(): String = account.email

}
