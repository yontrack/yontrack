package net.nemerosa.ontrack.extension.scorecard.security

import net.nemerosa.ontrack.model.security.GlobalFunction
import net.nemerosa.ontrack.model.security.RoleContributor
import net.nemerosa.ontrack.model.security.Roles
import org.springframework.stereotype.Component

/**
 * Grants [EstateManagement] to the built-in roles holding `LabelManagement`: the creator.
 *
 * The administrator gets it without being listed, as it gets every contributed function.
 */
@Component
class ScorecardRoleContributor : RoleContributor {

    override val globalFunctionContributionsForGlobalRoles: Map<String, List<Class<out GlobalFunction>>> get() =
        mapOf(
            Roles.GLOBAL_CREATOR to listOf(EstateManagement::class.java),
        )
}
