package net.nemerosa.ontrack.extension.notifications.subscriptions

import net.nemerosa.ontrack.extension.notifications.recording.NotificationRecordingAccess
import net.nemerosa.ontrack.model.security.*
import org.springframework.stereotype.Component

@Component
class SubscriptionsRoleContributor : RoleContributor {

    companion object {
        const val GLOBAL_SUBSCRIPTIONS_MANAGER = "GLOBAL_SUBSCRIPTIONS_MANAGER"
    }

    override val globalRoles get() = listOf(
        RoleDefinition(
            id = GLOBAL_SUBSCRIPTIONS_MANAGER,
            name = "Global subscriptions manager",
            description = "Right to manage subscriptions at global level",
        )
    )

    override val globalFunctionContributionsForGlobalRoles: Map<String, List<Class<out GlobalFunction>>> get() = mapOf(
        Roles.GLOBAL_ADMINISTRATOR to listOf(
            GlobalSubscriptionsManage::class.java,
            NotificationRecordingAccess::class.java,
        ),
        GLOBAL_SUBSCRIPTIONS_MANAGER to listOf(
            GlobalSubscriptionsManage::class.java,
            NotificationRecordingAccess::class.java,
        )
    )

    override val projectFunctionContributionsForGlobalRoles: Map<String, List<Class<out ProjectFunction>>> get() =
        mapOf(
            Roles.GLOBAL_ADMINISTRATOR to listOf(
                ProjectSubscriptionsRead::class.java,
                ProjectSubscriptionsWrite::class.java,
            ),
            Roles.GLOBAL_AUTOMATION to listOf(
                ProjectSubscriptionsRead::class.java,
                ProjectSubscriptionsWrite::class.java,
            ),
            Roles.GLOBAL_PARTICIPANT to listOf(
                ProjectSubscriptionsRead::class.java
            )
        )

    override val projectFunctionContributionsForProjectRoles: Map<String, List<Class<out ProjectFunction>>> get() =
        mapOf(
            Roles.PROJECT_PARTICIPANT to listOf(
                ProjectSubscriptionsRead::class.java,
            ),
            Roles.PROJECT_MANAGER to listOf(
                ProjectSubscriptionsRead::class.java,
                ProjectSubscriptionsWrite::class.java,
            ),
            Roles.PROJECT_OWNER to listOf(
                ProjectSubscriptionsRead::class.java,
                ProjectSubscriptionsWrite::class.java,
            ),
        )
}
