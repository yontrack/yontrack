package net.nemerosa.ontrack.model.security

import net.nemerosa.ontrack.model.Ack
import net.nemerosa.ontrack.model.structure.ID
import net.nemerosa.ontrack.model.structure.Project

/**
 * Management of accounts.
 */
interface AccountService {

    /**
     * List of accounts
     */
    val accounts: List<Account>

    /**
     * Creates a built-in account
     */
    fun create(input: AccountInput): Account

    /**
     * Gets an account using its ID
     */
    fun getAccount(accountId: ID): Account

    /**
     * Gets the groups for an account
     */
    fun getGroupsForAccount(accountId: ID): List<AccountGroup>

    /**
     * Updating an existing account
     *
     * @param accountId ID of the account to update
     * @param input     Update data
     * @return Updated account
     */
    fun updateAccount(accountId: ID, input: AccountInput): Account

    /**
     * Deletes an account
     */
    fun deleteAccount(accountId: ID): Ack

    /**
     * List of account groups
     */
    val accountGroups: List<AccountGroup>

    /**
     * Creation of an account group
     */
    fun createGroup(input: AccountGroupInput): AccountGroup

    /**
     * Getting a group
     */
    fun getAccountGroup(groupId: ID): AccountGroup

    /**
     * Updating a group
     */
    fun updateGroup(groupId: ID, input: AccountGroupInput): AccountGroup

    /**
     * Deleting a group.
     */
    fun deleteGroup(groupId: ID): Ack

    /**
     * Returns the list of _all_ account groups, together with the status for their selection
     * in the given account ID. The account ID may not be [set][ID.isSet],
     * meaning that none of the groups will be selected.
     *
     * @param accountId Account ID to get the groups for, or not [set][ID.isSet]
     * @return List of groups with their selection status
     */
    fun getAccountGroupsForSelection(accountId: ID): List<AccountGroupSelection>

    /**
     * Searches for a list of permission targets using the `token` as a part in the
     * name of the permission target.
     */
    fun searchPermissionTargets(token: String): Collection<PermissionTarget>

    /**
     * Searches for the permission targets to grant a role to on a project, using the
     * `token` as a part in the name of the permission target.
     *
     * Checked against the management of the permissions of this project
     * ([ProjectAuthorisationMgt]) instead of the global management of the accounts.
     *
     * @param token     Part of the name of the permission target
     * @param projectId ID of the project to grant a role on
     */
    fun searchPermissionTargets(token: String, projectId: ID): Collection<PermissionTarget>

    /**
     * Saves the global permission for the [PermissionTarget] defined
     * by the `type` and `id`, **replacing** all the global roles the target holds.
     * An unknown role is refused before anything is removed.
     *
     * @param type  Group or account level permission
     * @param id    ID of the group or account
     * @param input Permissions to set
     * @see grantGlobalPermission to add a role instead
     */
    fun saveGlobalPermission(type: PermissionTargetType, id: Int, input: PermissionInput): Ack

    /**
     * Grants a global role to the [PermissionTarget] defined
     * by the `type` and `id`, keeping the other global roles it holds.
     * Does nothing when the target already holds the role.
     *
     * @param type Group or account
     * @param id   ID of the group or account
     * @param role ID of the global role to grant
     * @throws net.nemerosa.ontrack.model.exceptions.RoleNotFoundException when the global role does not exist
     * @throws net.nemerosa.ontrack.model.exceptions.NotFoundException when the account or the group does not exist
     */
    fun grantGlobalPermission(type: PermissionTargetType, id: Int, role: String): Ack

    /**
     * Revokes one global role from the [PermissionTarget] defined
     * by the `type` and `id`, keeping the other global roles it holds.
     *
     * @param type Group or account
     * @param id   ID of the group or account
     * @param role ID of the global role to revoke
     * @throws net.nemerosa.ontrack.model.exceptions.RoleNotFoundException when the global role does not exist
     */
    fun revokeGlobalPermission(type: PermissionTargetType, id: Int, role: String): Ack

    /**
     * Gets the list of global permissions: one entry per target and role, since a target may hold
     * several global roles. The accounts are listed with [AccountManagement], the groups with
     * [AccountGroupManagement]; holding neither is refused.
     */
    val globalPermissions: Collection<GlobalPermission>

    /**
     * Deletes all the global roles of a target.
     */
    fun deleteGlobalPermission(type: PermissionTargetType, id: Int): Ack

    /**
     * Gets the list of permissions for a project: one entry per target and role, since a target may
     * hold several roles on a project.
     *
     * @param projectId ID of the project
     */
    fun getProjectPermissions(projectId: ID): Collection<ProjectPermission>

    /**
     * Saves the project permission for the [PermissionTarget] defined
     * by the `type` and `id`, **replacing** all the roles the target holds on
     * the project. An unknown role is refused before anything is removed.
     *
     * @see grantProjectPermission to add a role instead
     */
    fun saveProjectPermission(projectId: ID, type: PermissionTargetType, id: Int, input: PermissionInput): Ack

    /**
     * Grants a project role to the [PermissionTarget] defined
     * by the `type` and `id`, keeping the other roles it holds on the project.
     * Does nothing when the target already holds the role.
     *
     * @param projectId ID of the project
     * @param type      Group or account
     * @param id        ID of the group or account
     * @param role      ID of the project role to grant
     * @throws net.nemerosa.ontrack.model.exceptions.RoleNotFoundException when the project role does not exist
     * @throws net.nemerosa.ontrack.model.exceptions.NotFoundException when the project, the account or the group does not exist
     */
    fun grantProjectPermission(projectId: ID, type: PermissionTargetType, id: Int, role: String): Ack

    /**
     * Revokes one project role from the [PermissionTarget] defined
     * by the `type` and `id`, keeping the other roles it holds on the project.
     *
     * @param projectId ID of the project
     * @param type      Group or account
     * @param id        ID of the group or account
     * @param role      ID of the project role to revoke
     * @throws net.nemerosa.ontrack.model.exceptions.RoleNotFoundException when the project role does not exist
     */
    fun revokeProjectPermission(projectId: ID, type: PermissionTargetType, id: Int, role: String): Ack

    /**
     * Deletes all the project roles of a target on a project.
     */
    fun deleteProjectPermission(projectId: ID, type: PermissionTargetType, id: Int): Ack

    /**
     * Gets the list of project permissions for a given account
     *
     * @param account Account to get the permissions for
     * @return List of project roles
     */
    fun getProjectPermissionsForAccount(account: Account): Collection<ProjectRoleAssociation>

    /**
     * Gets all the global roles of an account, sorted by ID - not those of its groups.
     *
     * @param account Account
     * @return Global roles of the account, empty if none
     */
    fun getGlobalRolesForAccount(account: Account): List<GlobalRole>

    /**
     * Gets the list of accounts associated with this account group.
     *
     * @param accountGroup Account group
     * @return List of accounts
     */
    fun getAccountsForGroup(accountGroup: AccountGroup): List<Account>

    /**
     * Gets all the global roles of an account group, sorted by ID.
     *
     * @param group Account group
     * @return Global roles of the group, empty if none
     */
    fun getGlobalRolesForAccountGroup(group: AccountGroup): List<GlobalRole>

    /**
     * Gets the list of project permissions for a given account group
     *
     * @param group Account group to get the permissions for
     * @return List of project roles
     */
    fun getProjectPermissionsForAccountGroup(group: AccountGroup): Collection<ProjectRoleAssociation>

    /**
     * List of groups having the given global role
     *
     * @param globalRole Global role to search for
     * @return List of matching account groups
     */
    fun findAccountGroupsByGlobalRole(globalRole: GlobalRole): Collection<AccountGroup>

    /**
     * List of accounts having the given global role
     *
     * @param globalRole Global role to search for
     * @return List of matching accounts
     */
    fun findAccountsByGlobalRole(globalRole: GlobalRole): Collection<Account>

    /**
     * List of groups having the given project role
     *
     * @param project     Project
     * @param projectRole Role to search for
     * @return List of matching account groups
     */
    fun findAccountGroupsByProjectRole(project: Project, projectRole: ProjectRole): Collection<AccountGroup>

    /**
     * List of accounts having the given project role
     *
     * @param project     Project
     * @param projectRole Role to search for
     * @return List of matching accounts
     */
    fun findAccountsByProjectRole(project: Project, projectRole: ProjectRole): Collection<Account>

    /**
     * Finds an account using its name.
     *
     * @param username Name to look for
     * @return Account or null if not found
     */
    fun findAccountByName(username: String): Account?

    /**
     * Finds an account group using its name.
     *
     * @param name Name to look for
     * @return Account group or null if not found
     */
    fun findAccountGroupByName(name: String): AccountGroup?

}
