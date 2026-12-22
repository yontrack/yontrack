package net.nemerosa.ontrack.boot.ui

import net.nemerosa.ontrack.model.Ack
import net.nemerosa.ontrack.model.deprecation.DeprecationService
import net.nemerosa.ontrack.model.deprecation.DeprecationSurface
import net.nemerosa.ontrack.model.security.*
import net.nemerosa.ontrack.model.structure.ID
import org.springframework.web.bind.annotation.*

/**
 * Management of the global and project permissions.
 *
 * Every endpoint is deprecated (ADR 0023): only GraphQL handles the several roles an account or a
 * group may hold. The endpoints keep their former semantics: saving a permission replaces the
 * roles of the target, deleting it removes all of them.
 */
@RestController
@RequestMapping("/rest/accounts/permissions")
class PermissionController(
    private val accountService: AccountService,
    private val rolesService: RolesService,
    private val deprecationService: DeprecationService,
) {

    /**
     * Looking for a permission target
     *
     * @deprecated Removed in V7. Use the permissionTargets GraphQL query instead. See #2165
     */
    @Deprecated("Removed in V7. Use the permissionTargets GraphQL query instead. See #2165")
    @RequestMapping(value = ["search/{token:.*}"], method = [RequestMethod.GET])
    fun searchPermissionTargets(@PathVariable token: String): List<PermissionTarget> {
        deprecationService.deprecatedUsage(
            DeprecationSurface.REST,
            "GET /rest/accounts/permissions/search/{token}",
            "Removed in V7. Use the permissionTargets GraphQL query instead. See #2165"
        )
        return accountService.searchPermissionTargets(token).toList()
    }

    /**
     * List of global permissions
     *
     * @deprecated Removed in V7. Use the globalPermissions GraphQL query instead. See #2165
     */
    @Deprecated("Removed in V7. Use the globalPermissions GraphQL query instead. See #2165")
    @RequestMapping(value = ["globals"], method = [RequestMethod.GET])
    fun getGlobalPermissions(): List<GlobalPermission> {
        deprecationService.deprecatedUsage(
            DeprecationSurface.REST,
            "GET /rest/accounts/permissions/globals",
            "Removed in V7. Use the globalPermissions GraphQL query instead. See #2165"
        )
        return accountService.globalPermissions.toList()
    }

    /**
     * List of global roles
     *
     * @deprecated Removed in V7. Use the globalRoles GraphQL query instead. See #2165
     */
    @Deprecated("Removed in V7. Use the globalRoles GraphQL query instead. See #2165")
    @RequestMapping(value = ["globals/roles"], method = [RequestMethod.GET])
    fun getGlobalRoles(): List<GlobalRole> {
        deprecationService.deprecatedUsage(
            DeprecationSurface.REST,
            "GET /rest/accounts/permissions/globals/roles",
            "Removed in V7. Use the globalRoles GraphQL query instead. See #2165"
        )
        return rolesService.globalRoles
    }

    /**
     * Saving a global permission, replacing the global roles of the target
     *
     * @deprecated Removed in V7. Use the grantGlobalRoleToAccount and grantGlobalRoleToAccountGroup GraphQL mutations instead. See #2165
     */
    @Deprecated("Removed in V7. Use the grantGlobalRoleToAccount and grantGlobalRoleToAccountGroup GraphQL mutations instead. See #2165")
    @RequestMapping(value = ["globals/{type}/{id}"], method = [RequestMethod.PUT])
    fun saveGlobalPermission(
        @PathVariable type: PermissionTargetType,
        @PathVariable id: Int,
        @RequestBody input: PermissionInput,
    ): Ack {
        deprecationService.deprecatedUsage(
            DeprecationSurface.REST,
            "PUT /rest/accounts/permissions/globals/{type}/{id}",
            "Removed in V7. Use the grantGlobalRoleToAccount and grantGlobalRoleToAccountGroup GraphQL mutations instead. See #2165"
        )
        return accountService.saveGlobalPermission(type, id, input)
    }

    /**
     * Deleting a global permission, removing all the global roles of the target
     *
     * @deprecated Removed in V7. Use the revokeGlobalRoleFromAccount and revokeGlobalRoleFromAccountGroup GraphQL mutations instead. See #2165
     */
    @Deprecated("Removed in V7. Use the revokeGlobalRoleFromAccount and revokeGlobalRoleFromAccountGroup GraphQL mutations instead. See #2165")
    @RequestMapping(value = ["globals/{type}/{id}"], method = [RequestMethod.DELETE])
    fun deleteGlobalPermission(@PathVariable type: PermissionTargetType, @PathVariable id: Int): Ack {
        deprecationService.deprecatedUsage(
            DeprecationSurface.REST,
            "DELETE /rest/accounts/permissions/globals/{type}/{id}",
            "Removed in V7. Use the revokeGlobalRoleFromAccount and revokeGlobalRoleFromAccountGroup GraphQL mutations instead. See #2165"
        )
        return accountService.deleteGlobalPermission(type, id)
    }

    /**
     * List of project roles
     *
     * @deprecated Removed in V7. Use the Project.projectRoles GraphQL field instead. See #2165
     */
    @Deprecated("Removed in V7. Use the Project.projectRoles GraphQL field instead. See #2165")
    @RequestMapping(value = ["projects/roles"], method = [RequestMethod.GET])
    fun getProjectRoles(): List<ProjectRole> {
        deprecationService.deprecatedUsage(
            DeprecationSurface.REST,
            "GET /rest/accounts/permissions/projects/roles",
            "Removed in V7. Use the Project.projectRoles GraphQL field instead. See #2165"
        )
        return rolesService.projectRoles
    }

    /**
     * List of permissions for a project.
     *
     * @deprecated Removed in V7. Use the Project.projectRoles GraphQL field instead. See #2165
     */
    @Deprecated("Removed in V7. Use the Project.projectRoles GraphQL field instead. See #2165")
    @RequestMapping(value = ["projects/{projectId}"], method = [RequestMethod.GET])
    fun getProjectPermissions(@PathVariable projectId: ID): List<ProjectPermission> {
        deprecationService.deprecatedUsage(
            DeprecationSurface.REST,
            "GET /rest/accounts/permissions/projects/{projectId}",
            "Removed in V7. Use the Project.projectRoles GraphQL field instead. See #2165"
        )
        return accountService.getProjectPermissions(projectId).toList()
    }

    /**
     * Saving a project permission, replacing the roles of the target on the project
     *
     * @deprecated Removed in V7. Use the grantProjectRoleToAccount and grantProjectRoleToAccountGroup GraphQL mutations instead. See #2165
     */
    @Deprecated("Removed in V7. Use the grantProjectRoleToAccount and grantProjectRoleToAccountGroup GraphQL mutations instead. See #2165")
    @RequestMapping(value = ["projects/{projectId}/{type}/{id}"], method = [RequestMethod.PUT])
    fun saveProjectPermission(
        @PathVariable projectId: ID,
        @PathVariable type: PermissionTargetType,
        @PathVariable id: Int,
        @RequestBody input: PermissionInput,
    ): Ack {
        deprecationService.deprecatedUsage(
            DeprecationSurface.REST,
            "PUT /rest/accounts/permissions/projects/{projectId}/{type}/{id}",
            "Removed in V7. Use the grantProjectRoleToAccount and grantProjectRoleToAccountGroup GraphQL mutations instead. See #2165"
        )
        return accountService.saveProjectPermission(projectId, type, id, input)
    }

    /**
     * Deleting a project permission, removing all the roles of the target on the project
     *
     * @deprecated Removed in V7. Use the revokeProjectRoleFromAccount and revokeProjectRoleFromAccountGroup GraphQL mutations instead. See #2165
     */
    @Deprecated("Removed in V7. Use the revokeProjectRoleFromAccount and revokeProjectRoleFromAccountGroup GraphQL mutations instead. See #2165")
    @RequestMapping(value = ["projects/{projectId}/{type}/{id}"], method = [RequestMethod.DELETE])
    fun deleteProjectPermission(
        @PathVariable projectId: ID,
        @PathVariable type: PermissionTargetType,
        @PathVariable id: Int,
    ): Ack {
        deprecationService.deprecatedUsage(
            DeprecationSurface.REST,
            "DELETE /rest/accounts/permissions/projects/{projectId}/{type}/{id}",
            "Removed in V7. Use the revokeProjectRoleFromAccount and revokeProjectRoleFromAccountGroup GraphQL mutations instead. See #2165"
        )
        return accountService.deleteProjectPermission(projectId, type, id)
    }

}
