package net.nemerosa.ontrack.extension.general

import tools.jackson.databind.JsonNode
import net.nemerosa.ontrack.extension.support.AbstractPropertyType
import net.nemerosa.ontrack.json.parse
import net.nemerosa.ontrack.model.json.schema.JsonType
import net.nemerosa.ontrack.model.json.schema.JsonTypeBuilder
import net.nemerosa.ontrack.model.json.schema.toType
import net.nemerosa.ontrack.model.security.ProjectConfig
import net.nemerosa.ontrack.model.security.SecurityService
import net.nemerosa.ontrack.model.structure.ProjectEntity
import net.nemerosa.ontrack.model.structure.ProjectEntityType
import org.springframework.stereotype.Component

/**
 * Schedule of the runs of a validation stamp (#2278).
 *
 * Never rename this class: its fully qualified name is the storage ID of the property.
 */
@Component
class ValidationSchedulePropertyType(
    extensionFeature: GeneralExtensionFeature,
) : AbstractPropertyType<ValidationScheduleProperty>(extensionFeature) {

    override val name: String = "Validation schedule"

    override val description: String =
        "Cron schedule of the runs of a validation stamp: for validations running on the build under test, such as a soak test every 15 minutes on the canary, or only in a scheduled job on the latest build of the branch, such as a nightly one."

    override val supportedEntityTypes: Set<ProjectEntityType> = setOf(ProjectEntityType.VALIDATION_STAMP)

    override fun createConfigJsonType(jsonTypeBuilder: JsonTypeBuilder): JsonType =
        jsonTypeBuilder.toType(ValidationScheduleProperty::class)

    override fun canEdit(entity: ProjectEntity, securityService: SecurityService): Boolean =
        securityService.isProjectFunctionGranted(entity, ProjectConfig::class.java)

    override fun canView(entity: ProjectEntity, securityService: SecurityService): Boolean = true

    override fun fromClient(node: JsonNode): ValidationScheduleProperty = fromStorage(node).validate()

    override fun fromStorage(node: JsonNode): ValidationScheduleProperty = node.parse()

    override fun replaceValue(
        value: ValidationScheduleProperty,
        replacementFunction: (String) -> String,
    ) = value
}
