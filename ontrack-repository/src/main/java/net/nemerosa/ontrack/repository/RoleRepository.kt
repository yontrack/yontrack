package net.nemerosa.ontrack.repository

import net.nemerosa.ontrack.model.Ack
import net.nemerosa.ontrack.model.security.Account
import net.nemerosa.ontrack.model.security.AccountGroup
import net.nemerosa.ontrack.model.security.GlobalRole
import net.nemerosa.ontrack.model.security.ProjectRole
import net.nemerosa.ontrack.model.security.ProjectRoleAssociation
import net.nemerosa.ontrack.model.structure.ID
import net.nemerosa.ontrack.model.structure.Project
import java.util.Optional
import java.util.function.BiFunction
import java.util.function.Function

interface RoleRepository {

    /**
     * Gets all the global roles of an account, sorted by ID - an account may hold several global roles.
     */
    fun findGlobalRolesByAccount(accountId: Int): List<String>

    fun findProjectRoleAssociationsByAccount(
        accountId: Int,
        projectRoleAssociationMapper: BiFunction<Int, String, Optional<ProjectRoleAssociation>>,
    ): Collection<ProjectRoleAssociation>

    /**
     * Gets all the roles of an account on a project - an account may hold several roles on a project.
     */
    fun findProjectRoleAssociationsByAccount(
        accountId: Int,
        projectId: Int,
        projectRoleAssociationMapper: BiFunction<Int, String, Optional<ProjectRoleAssociation>>,
    ): Collection<ProjectRoleAssociation>

    /**
     * Replaces all the global roles of the account by the given one.
     *
     * Kept for the replace semantics of [net.nemerosa.ontrack.model.security.AccountService.saveGlobalPermission]
     * until its callers move to [grantGlobalRoleForAccount].
     */
    fun saveGlobalRoleForAccount(accountId: Int, role: String): Ack

    /**
     * Replaces all the global roles of the group by the given one.
     *
     * Kept for the replace semantics of [net.nemerosa.ontrack.model.security.AccountService.saveGlobalPermission]
     * until its callers move to [grantGlobalRoleForGroup].
     */
    fun saveGlobalRoleForGroup(accountGroupId: Int, role: String): Ack

    /**
     * Grants a global role to an account, keeping its other global roles.
     * Does nothing when the account already holds the role.
     */
    fun grantGlobalRoleForAccount(accountId: Int, role: String): Ack

    /**
     * Grants a global role to a group, keeping its other global roles.
     * Does nothing when the group already holds the role.
     */
    fun grantGlobalRoleForGroup(accountGroupId: Int, role: String): Ack

    /**
     * Revokes one global role of an account, keeping its other global roles.
     *
     * @return OK if the role was held and is now removed
     */
    fun revokeGlobalRoleForAccount(accountId: Int, role: String): Ack

    /**
     * Revokes one global role of a group, keeping its other global roles.
     *
     * @return OK if the role was held and is now removed
     */
    fun revokeGlobalRoleForGroup(accountGroupId: Int, role: String): Ack

    /**
     * Gets all the global roles of a group, sorted by ID - a group may hold several global roles.
     */
    fun findGlobalRolesByGroup(groupId: Int): List<String>

    fun findProjectRoleAssociationsByGroup(
        groupId: Int,
        projectRoleAssociationMapper: BiFunction<Int, String, Optional<ProjectRoleAssociation>>,
    ): Collection<ProjectRoleAssociation>

    /**
     * Gets all the roles of a group on a project - a group may hold several roles on a project.
     */
    fun findProjectRoleAssociationsByGroup(
        groupId: Int,
        projectId: Int,
        projectRoleAssociationMapper: BiFunction<Int, String, Optional<ProjectRoleAssociation>>,
    ): Collection<ProjectRoleAssociation>

    /**
     * Removes all the global roles of the account.
     */
    fun deleteGlobalRoleForAccount(accountId: Int): Ack

    /**
     * Removes all the global roles of the group.
     */
    fun deleteGlobalRoleForGroup(groupId: Int): Ack

    /**
     * Replaces all the roles of the account on the project by the given one.
     *
     * Kept for the replace semantics of [net.nemerosa.ontrack.model.security.AccountService.saveProjectPermission]
     * until its callers move to [grantProjectRoleForAccount].
     */
    fun saveProjectRoleForAccount(projectId: Int, accountId: Int, role: String): Ack

    /**
     * Replaces all the roles of the group on the project by the given one.
     *
     * Kept for the replace semantics of [net.nemerosa.ontrack.model.security.AccountService.saveProjectPermission]
     * until its callers move to [grantProjectRoleForGroup].
     */
    fun saveProjectRoleForGroup(projectId: Int, accountGroupId: Int, role: String): Ack

    /**
     * Grants a role to an account on a project, keeping the other roles of the account on this project.
     * Does nothing when the account already holds the role.
     */
    fun grantProjectRoleForAccount(projectId: Int, accountId: Int, role: String): Ack

    /**
     * Grants a role to a group on a project, keeping the other roles of the group on this project.
     * Does nothing when the group already holds the role.
     */
    fun grantProjectRoleForGroup(projectId: Int, accountGroupId: Int, role: String): Ack

    /**
     * Revokes one role of an account on a project, keeping its other roles.
     *
     * @return OK if the role was held and is now removed
     */
    fun revokeProjectRoleForAccount(projectId: Int, accountId: Int, role: String): Ack

    /**
     * Revokes one role of a group on a project, keeping its other roles.
     *
     * @return OK if the role was held and is now removed
     */
    fun revokeProjectRoleForGroup(projectId: Int, accountGroupId: Int, role: String): Ack

    /**
     * Removes all the roles of the account on the project.
     */
    fun deleteProjectRoleForAccount(projectId: Int, accountId: Int): Ack

    /**
     * Removes all the roles of the group on the project.
     */
    fun deleteProjectRoleForGroup(projectId: Int, accountGroupId: Int): Ack

    /**
     * List of groups having the given global role
     *
     * @param globalRole Global role to search for
     * @return List of matching account groups
     */
    fun findAccountGroupsByGlobalRole(
        globalRole: GlobalRole,
        accountGroupLoader: Function<ID, AccountGroup>,
    ): Collection<AccountGroup>

    /**
     * List of accounts having the given global role
     *
     * @param globalRole Global role to search for
     * @return List of matching accounts
     */
    fun findAccountsByGlobalRole(
        globalRole: GlobalRole,
        accountLoader: Function<ID, Account>,
    ): Collection<Account>

    /**
     * List of groups having the given project role
     *
     * @param project     Project
     * @param projectRole Role to search for
     * @return List of matching account groups
     */
    fun findAccountGroupsByProjectRole(
        project: Project,
        projectRole: ProjectRole,
        accountGroupLoader: Function<ID, AccountGroup>,
    ): Collection<AccountGroup>

    /**
     * List of accounts having the given project role
     *
     * @param project     Project
     * @param projectRole Role to search for
     * @return List of matching accounts
     */
    fun findAccountsByProjectRole(
        project: Project,
        projectRole: ProjectRole,
        accountLoader: Function<ID, Account>,
    ): Collection<Account>
}
