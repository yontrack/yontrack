package net.nemerosa.ontrack.extension.workflows.acl

import net.nemerosa.ontrack.model.security.GlobalFunction
import net.nemerosa.ontrack.model.security.RoleContributor
import net.nemerosa.ontrack.model.security.Roles
import org.springframework.stereotype.Component

@Component
class WorkflowRoleContributor : RoleContributor {

    override val globalFunctionContributionsForGlobalRoles: Map<String, List<Class<out GlobalFunction>>> get() =
        mapOf(
            Roles.GLOBAL_ADMINISTRATOR to listOf(
                WorkflowRegistration::class.java,
                WorkflowAudit::class.java,
                WorkflowStop::class.java,
            ),
        )

}