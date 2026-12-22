package net.nemerosa.ontrack.model.security

/**
 * Components which contributes some functions to a role.
 */
interface RoleContributor {

    /**
     * Gets a list of global roles to add.
     *
     * The parent role (if defined) functions are inherited by the new role. If the parent role is `null`,
     * the role will not have any inherited function.
     */
    val globalRoles: List<RoleDefinition>
        get() = emptyList()

    /**
     * Gets a list of project roles to add.
     *
     * The parent role (if defined) functions are inherited by the new role. If the parent role is `null`,
     * the role will not have any inherited function.
     */
    val projectRoles: List<RoleDefinition>
        get() = emptyList()

    /**
     * Gets the list of functions to contribute per global role.
     *
     * @return List of [GlobalFunction] per role - none of them must be annotated with the
     * [CoreFunction] annotation.
     */
    val globalFunctionContributionsForGlobalRoles: Map<String, List<Class<out GlobalFunction>>>
        get() = emptyMap()

    /**
     * Gets the list of project functions to contribute per global role.
     *
     * @return List of [ProjectFunction] per role - none of them must be annotated with the
     * [CoreFunction] annotation.
     */
    val projectFunctionContributionsForGlobalRoles: Map<String, List<Class<out ProjectFunction>>>
        get() = emptyMap()

    /**
     * Gets the list of functions to contribute per project role.
     *
     * @return List of [ProjectFunction] per role - none of them must be annotated with the
     * [CoreFunction] annotation.
     */
    val projectFunctionContributionsForProjectRoles: Map<String, List<Class<out ProjectFunction>>>
        get() = emptyMap()

}
